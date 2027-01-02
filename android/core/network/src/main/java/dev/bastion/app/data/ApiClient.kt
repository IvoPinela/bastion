package dev.bastion.app.data

import dev.bastion.core.network.R
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private val JSON_BODY = "application/json; charset=utf-8".toMediaType()
private val BYTES_BODY = "application/octet-stream".toMediaType()

/** The address as it will be used, or null when it is not a plain https address. */
fun serverAddress(typed: String): String? {
    val text = typed.trim().trimEnd('/')
    if (!text.startsWith("https://", ignoreCase = true)) return null
    val url = text.toHttpUrlOrNull() ?: return null
    val plain = url.username.isEmpty() && url.password.isEmpty() &&
        url.query == null && url.fragment == null
    return if (plain) url.toString().trimEnd('/') else null
}

/** The server's own words are in English, so the status picks a translatable text. */
internal fun errorText(status: Int): Int = when (status) {
    403 -> R.string.api_error_forbidden
    404 -> R.string.api_error_not_found
    409 -> R.string.api_error_conflict
    413 -> R.string.api_error_file_too_large
    415 -> R.string.api_error_file_type
    400, 422 -> R.string.api_error_rejected
    429 -> R.string.login_error_too_many
    in 500..599 -> R.string.api_error_unavailable
    else -> R.string.api_error_unexpected
}

/**
 * The Bastion API, called as the signed-in person. Each area of the app builds its own
 * repository on top of [get], [post], [put], [patch], [delete] and [upload].
 */
class ApiClient(
    server: String,
    private val auth: AuthClient,
    private val vault: TokenVault,
    val messages: Messages,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build(),
) {
    val address = requireNotNull(serverAddress(server)) { "The server must use https." }
    private val base = requireNotNull(address.toHttpUrlOrNull())

    private val refreshing = Mutex()
    private val stored = Any() // guards the vault against a late refresh after sign out
    @Volatile private var session: Session? = null
    @Volatile private var closed = false

    /** Signs in with a password and remembers the session. */
    suspend fun signIn(email: String, password: String) {
        keep(auth.signIn(email, password))
    }

    /** Signs in with the remembered session. False when there is none. */
    suspend fun restore(): Boolean {
        val token = withContext(Dispatchers.IO) { vault.load() } ?: return false
        renew(token)
        return true
    }

    /**
     * Forgets the stored token before returning; telling the sign-in service is then
     * done in the background, so this is safe to call from a click.
     */
    fun signOut() {
        val old: Session?
        synchronized(stored) {
            closed = true
            old = session
            session = null
            vault.clear()
        }
        if (old == null) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val live = if (!old.expiring()) old else try {
                auth.refresh(old.refreshToken)
            } catch (e: RepositoryException) {
                return@launch
            }
            auth.signOut(live.accessToken)
        }
    }

    private fun keep(new: Session) {
        synchronized(stored) {
            if (closed) throw signedOut()
            session = new
            vault.save(new.refreshToken)
        }
    }

    // Refresh tokens are single use: once the request is sent, the answer must be saved
    // even if the screen that asked for it has gone away.
    private suspend fun renew(refreshToken: String): Session = withContext(NonCancellable) {
        try {
            auth.refresh(refreshToken).also { keep(it) }
        } catch (e: SignedOutException) {
            synchronized(stored) {
                session = null
                vault.clear()
            }
            throw e
        }
    }

    /** A usable access token; [rejected] is one the API has just refused. */
    private suspend fun accessToken(rejected: String? = null): String = refreshing.withLock {
        val current = session ?: throw signedOut()
        if (!current.expiring() && current.accessToken != rejected) current.accessToken
        else renew(current.refreshToken).accessToken
    }

    private fun signedOut() = SignedOutException(messages[R.string.login_error_session_ended])

    private suspend fun request(
        method: String,
        path: List<String>,
        body: RequestBody? = null,
        query: Map<String, String> = emptyMap(),
        patient: Boolean = false,
    ): String = withContext(Dispatchers.IO) {
        // The local AI takes minutes; everything else should answer quickly.
        val client = if (patient) {
            http.newBuilder().readTimeout(12, TimeUnit.MINUTES).build()
        } else http
        val url = base.newBuilder().apply {
            path.forEach { addPathSegment(it) }
            query.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build()

        fun attempt(token: String): Pair<Int, String> {
            val request = Request.Builder().url(url)
                .header("Authorization", "Bearer $token")
                .method(method, body)
                .build()
            return try {
                client.newCall(request).execute().use { it.code to it.body?.string().orEmpty() }
            } catch (e: IOException) {
                throw RepositoryException(messages[R.string.api_error_unreachable])
            }
        }

        val token = accessToken()
        var (status, text) = attempt(token)
        if (status == 401) {
            val again = attempt(accessToken(rejected = token))
            status = again.first
            text = again.second
            if (status == 401) throw signedOut()
        }
        if (status == 409) throw ConflictException(messages[errorText(status)])
        if (status !in 200..299) throw RepositoryException(messages[errorText(status)])
        text
    }

    suspend fun get(path: List<String>, query: Map<String, String> = emptyMap()): String =
        request("GET", path, query = query)

    suspend fun post(
        path: List<String>,
        body: JSONObject = JSONObject(),
        query: Map<String, String> = emptyMap(),
    ): String = request("POST", path, body.body(), query)

    suspend fun put(path: List<String>, body: JSONObject): String =
        request("PUT", path, body.body())

    suspend fun patch(path: List<String>, body: JSONObject): String =
        request("PATCH", path, body.body())

    suspend fun delete(path: List<String>) {
        request("DELETE", path)
    }

    /** Sends the raw bytes of a file; its name and kind travel in the query. */
    suspend fun upload(
        path: List<String>,
        data: ByteArray,
        query: Map<String, String>,
        patient: Boolean = false,
    ): String = request("POST", path, data.toRequestBody(BYTES_BODY), query, patient)

    /** The server's own file store answers with a path below its address. */
    fun resolve(url: String): String = if (url.startsWith("/")) address + url else url

    /** Turns a malformed answer into a message that can be shown. */
    inline fun <T> read(parse: () -> T): T = try {
        parse()
    } catch (e: JSONException) {
        throw unexpected()
    } catch (e: DateTimeParseException) {
        throw unexpected()
    } catch (e: NumberFormatException) {
        throw unexpected()
    }

    fun unexpected() = RepositoryException(messages[R.string.api_error_unexpected])

    fun tooLarge() = RepositoryException(messages[R.string.api_error_file_too_large])

    suspend fun <T> list(path: List<String>, item: (JSONObject) -> T): List<T> {
        val text = get(path)
        return read {
            val array = JSONArray(text)
            List(array.length()) { item(array.getJSONObject(it)) }
        }
    }

    private fun JSONObject.body(): RequestBody = toString().toRequestBody(JSON_BODY)
}

/** A text field that may be null. */
fun JSONObject.text(name: String): String = if (isNull(name)) "" else getString(name)

/** Money travels as text, so that no cent is lost. */
fun JSONObject.money(name: String): BigDecimal = BigDecimal(getString(name))
