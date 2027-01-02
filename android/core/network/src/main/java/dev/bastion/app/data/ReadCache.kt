package dev.bastion.app.data

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.withContext

/** An answer of the server as it was at [savedAt] (milliseconds since 1970). */
class CachedRead(val text: String, val savedAt: Long)

/** The answers kept on the device. [owner] is one person on one server. */
interface ReadCache {
    fun get(owner: String, key: String): CachedRead?
    fun put(owner: String, key: String, text: String)
    fun remove(owner: String, key: String)
    /** Notes who is signed in to [address], and drops the answers kept for anyone else. */
    fun signedIn(address: String, user: String)
}

/** In a coroutine with this, reads fail without a server instead of using saved ones. */
object FreshOnly : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<FreshOnly>
}

/** In a coroutine with this, reads come from what is saved, without asking the server. */
object SavedOnly : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<SavedOnly>
}

/** [load] made of saved answers only; null when not everything it needs is saved. */
suspend fun <T> saved(load: suspend () -> T): T? = try {
    withContext(SavedOnly) { load() }
} catch (e: RepositoryException) {
    null
}

/**
 * For a screen: what is saved at once when [nothingShown], then the server's answer.
 * [show] is told whether the figures are current; only those may be edited.
 */
suspend fun <T> savedThenFresh(
    nothingShown: Boolean,
    load: suspend () -> T,
    show: (T, current: Boolean) -> Unit,
) {
    if (nothingShown) saved(load)?.let { show(it, false) }
    val fresh = try {
        withContext(FreshOnly) { load() }
    } catch (e: UnreachableException) {
        // No server: the saved answers again, now marked as such.
        show(load(), false)
        return
    }
    show(fresh, true)
}

private val HOUSE_READS = setOf(
    "rooms", "materials", "expenses", "property", "summary", "loan", "loan/changes", "invest",
    "alerts-due", "outlook/factors", "outlook/works",
)

/**
 * The reads worth keeping: what the home, money and works screens show. Signed links,
 * tokens and the files themselves are never among them.
 */
internal fun cacheable(path: List<String>): Boolean = when {
    path == listOf("houses") || path == listOf("budget") -> true
    path.size >= 3 && path[0] == "houses" ->
        path.drop(2).joinToString("/") in HOUSE_READS || (path.size == 4 && path[2] == "tax")
    else -> false
}

/** Who an access token is for. The server still checks the token itself. */
internal fun subjectOf(accessToken: String): String? = runCatching {
    val payload = String(java.util.Base64.getUrlDecoder().decode(accessToken.split('.')[1]))
    Regex(""""sub"\s*:\s*"([A-Za-z0-9-]+)"""").find(payload)?.groupValues?.get(1)
}.getOrNull()
