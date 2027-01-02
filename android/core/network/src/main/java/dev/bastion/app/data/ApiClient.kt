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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
private const val SILENT_MILLIS = 15_000L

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
    /** Where answers are kept to be shown without a connection; null keeps nothing. */
    private val cache: ReadCache? = null,
) {
    val address = requireNotNull(serverAddress(server)) { "The server must use https." }
    private val base = requireNotNull(address.toHttpUrlOrNull())

    private val refreshing = Mutex()
    private val stored = Any() // guards the vault against a late refresh after sign out
    @Volatile private var session: Session? = null
    @Volatile private var closed = false
    /** Opened without a connection: the stored token is renewed when one returns. */
    @Volatile private var resumed = false

    /** Who is signed in, known also when resumed without a connection. */
    @Volatile var userId: String? = null
        private set

    /** What cached and queued data belong to: this person on this server. */
    val owner: String? get() = userId?.let { "$address|$it" }

    /** When the server last failed to answer; 0 after an answer. */
    @Volatile private var silentSince = 0L

    private val kept = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Reads answered from saved data, with the time each was saved. */
    val savedReads: StateFlow<Map<String, Long>> = kept.asStateFlow()

    /** For a screen that was left: what it showed no longer needs marking. */
    fun forgetSavedReads() {
        kept.value = emptyMap()
    }

    private val over = MutableStateFlow(false)
    /** The sign-in service no longer accepts this session. */
    val ended: StateFlow<Boolean> = over.asStateFlow()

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
     * Opens the session of [user] without asking the server, for when it cannot be
     * reached. The stored token stays where it is and is used later.
     */
    fun resume(user: String) {
        synchronized(stored) {
            if (closed) return
            userId = user
            resumed = true
        }
    }

    /**
     * Forgets the stored token before returning; telling the sign-in service is then
     * done in the background, so this is safe to call from a click.
     */
    fun signOut() {
        val old: Session?
        val unused: String?
        synchronized(stored) {
            closed = true
            old = session
            unused = if (old == null && resumed) vault.load() else null
            session = null
            vault.clear()
        }
        kept.value = emptyMap()
        if (old == null && unused == null) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val live = if (old != null && !old.expiring()) old else try {
                auth.refresh(old?.refreshToken ?: unused ?: return@launch)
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
            subjectOf(new.accessToken)?.let {
                userId = it
                cache?.signedIn(address, it)
            }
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
            over.value = true
            throw e
        }
    }

    /** A usable access token; [rejected] is one the API has just refused. */
    private suspend fun accessToken(rejected: String? = null): String = refreshing.withLock {
        val current = session ?: run {
            val token = (if (resumed && !closed) vault.load() else null) ?: throw signedOut()
            return@withLock renew(token).accessToken
        }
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
                throw UnreachableException(messages[R.string.api_error_unreachable])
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
        if (status == 429 || status >= 500) {
            throw UnreachableException(messages[errorText(status)])
        }
        // Gone, or no longer shared with this person: the saved copy goes too.
        if (method == "GET" && (status == 403 || status == 404)) {
            val who = owner
            if (who != null) cache?.remove(who, cacheKey(path, query))
        }
        if (status !in 200..299) throw RepositoryException(messages[errorText(status)])
        text
    }

    private fun cacheKey(path: List<String>, query: Map<String, String>) =
        path.joinToString("/") +
            query.entries.sortedBy { it.key }.joinToString("") { "&${it.key}=${it.value}" }

    /**
     * Reads from the server. When it cannot be reached, the last answer kept for this
     * person is given instead and noted in [savedReads], unless [FreshOnly] is asked.
     */
    suspend fun get(path: List<String>, query: Map<String, String> = emptyMap()): String {
        if (currentCoroutineContext()[SavedOnly.Key] != null) return savedAnswer(path, query)
        if (cache == null || !cacheable(path)) return request("GET", path, query = query)
        val key = cacheKey(path, query)
        val fresh = currentCoroutineContext()[FreshOnly.Key] != null
        // A server that is off can take many seconds to fail: just after it did, what
        // is saved is shown at once instead of waiting again for every figure.
        val who = owner
        if (!fresh && !closed && who != null &&
            System.currentTimeMillis() - silentSince < SILENT_MILLIS
        ) {
            val found = withContext(Dispatchers.IO) { cache.get(who, key) }
            if (found != null) {
                kept.update { it + (key to found.savedAt) }
                return found.text
            }
        }
        return try {
            val text = request("GET", path, query = query)
            silentSince = 0
            val now = owner
            if (now != null && !closed) withContext(Dispatchers.IO) { cache.put(now, key, text) }
            kept.update { it - key }
            text
        } catch (e: UnreachableException) {
            silentSince = System.currentTimeMillis()
            val now = owner
            val found = if (fresh || now == null || closed) null
            else withContext(Dispatchers.IO) { cache.get(now, key) }
            if (found == null) throw e
            kept.update { it + (key to found.savedAt) }
            found.text
        }
    }

    // Not noted in savedReads: the server's answer is being asked for next.
    private suspend fun savedAnswer(path: List<String>, query: Map<String, String>): String {
        val who = owner
        val found = if (cache == null || who == null || closed || !cacheable(path)) null
        else withContext(Dispatchers.IO) { cache.get(who, cacheKey(path, query)) }
        return found?.text ?: throw UnreachableException(messages[R.string.api_error_unreachable])
    }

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
