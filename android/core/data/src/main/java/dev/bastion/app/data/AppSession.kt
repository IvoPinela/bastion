package dev.bastion.app.data

/**
 * Who is using the app. [client] is null in the demo: every area then works on invented
 * data kept in memory.
 */
class AppSession(val client: ApiClient? = null) {
    val isDemo: Boolean get() = client == null

    /** Tenants; also the list of houses. */
    val tenants: Repository = client?.let { ApiRepository(it) } ?: DemoRepository()

    private val kept = mutableMapOf<String, Any>()

    /** One repository per area and session, so that demo changes survive navigation. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> keep(key: String, create: () -> T): T = kept.getOrPut(key, create) as T

    fun signOut() {
        client?.signOut()
    }
}
