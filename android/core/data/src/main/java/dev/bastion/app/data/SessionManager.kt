package dev.bastion.app.data

import javax.inject.Inject
import javax.inject.Singleton

/** The session in use, so that Hilt can hand each ViewModel the matching repositories. */
@Singleton
class SessionManager @Inject constructor() {
    @Volatile var session: AppSession? = null

    fun require(): AppSession = checkNotNull(session) { "Nobody is signed in." }
}
