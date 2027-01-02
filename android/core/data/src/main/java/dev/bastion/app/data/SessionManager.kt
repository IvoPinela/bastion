package dev.bastion.app.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex

/** The session in use, so that Hilt can hand each ViewModel the matching repositories. */
@Singleton
class SessionManager @Inject constructor() {
    @Volatile var session: AppSession? = null

    /**
     * Held while a remembered session is restored: the stored token works only once,
     * so the screens and the background jobs must not renew it side by side.
     */
    val restoring = Mutex()

    fun require(): AppSession = checkNotNull(session) { "Nobody is signed in." }
}
