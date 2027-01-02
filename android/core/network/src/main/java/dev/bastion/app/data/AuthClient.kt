package dev.bastion.app.data

import dev.bastion.core.network.R
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject

/** The text of a string resource, so that errors can be shown in the person's language. */
fun interface Messages {
    operator fun get(id: Int): String
}

/** Tokens of a signed-in person. Deliberately not a data class: never printed. */
class Session(val accessToken: String, val refreshToken: String, val expiresAtMillis: Long) {
    fun expiring(nowMillis: Long = System.currentTimeMillis()): Boolean =
        nowMillis > expiresAtMillis - RENEW_MARGIN_MILLIS

    private companion object {
        const val RENEW_MARGIN_MILLIS = 60_000L
    }
}

private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

/** Email and password sign-in with Supabase Auth, using the publishable key. */
open class AuthClient(
    supabaseUrl: String,
    private val key: String,
    private val messages: Messages,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {
    private val base: HttpUrl? = supabaseUrl.toHttpUrlOrNull()?.takeIf { it.isHttps }

    /** False when the app was built without the sign-in settings. */
    val configured: Boolean = base != null && key.isNotEmpty()

    suspend fun signIn(email: String, password: String): Session = token(
        "password",
        JSONObject().put("email", email).put("password", password),
        RepositoryException(messages[R.string.login_error_credentials]),
    )

    open suspend fun refresh(refreshToken: String): Session = token(
        "refresh_token",
        JSONObject().put("refresh_token", refreshToken),
        SignedOutException(messages[R.string.login_error_session_ended]),
    )

    /** Best effort: the tokens are forgotten either way. */
    suspend fun signOut(accessToken: String) {
        withContext(Dispatchers.IO) {
            val url = endpoint("logout")?.addQueryParameter("scope", "local")?.build()
                ?: return@withContext
            val request = Request.Builder().url(url)
                .header("apikey", key)
                .header("Authorization", "Bearer $accessToken")
                .post(ByteArray(0).toRequestBody())
                .build()
            try {
                http.newCall(request).execute().close()
            } catch (e: IOException) {
                // Nothing to tell the person: this device has already forgotten them.
            }
        }
    }

    private fun endpoint(name: String): HttpUrl.Builder? =
        base?.newBuilder()?.addPathSegment("auth")?.addPathSegment("v1")?.addPathSegment(name)

    private suspend fun token(
        grant: String, body: JSONObject, refused: RepositoryException,
    ): Session = withContext(Dispatchers.IO) {
        val url = endpoint("token")?.addQueryParameter("grant_type", grant)?.build()
        if (url == null || !configured) {
            throw RepositoryException(messages[R.string.login_error_not_configured])
        }
        val request = Request.Builder().url(url)
            .header("apikey", key)
            .post(body.toString().toRequestBody(JSON_TYPE))
            .build()
        val problem = RepositoryException(messages[R.string.login_error_service])
        try {
            http.newCall(request).execute().use { response ->
                when {
                    response.code == 429 ->
                        throw UnreachableException(messages[R.string.login_error_too_many])
                    response.code in listOf(400, 401, 403, 422) -> throw refused
                    response.code >= 500 ->
                        throw UnreachableException(messages[R.string.login_error_service])
                    !response.isSuccessful -> throw problem
                }
                val data = JSONObject(response.body?.string().orEmpty())
                Session(
                    data.getString("access_token"),
                    data.getString("refresh_token"),
                    System.currentTimeMillis() + data.getLong("expires_in") * 1000,
                )
            }
        } catch (e: IOException) {
            throw UnreachableException(messages[R.string.login_error_unreachable])
        } catch (e: JSONException) {
            throw problem
        }
    }
}
