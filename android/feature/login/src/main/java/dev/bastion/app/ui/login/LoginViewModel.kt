package dev.bastion.app.ui.login

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.bastion.core.network.BuildConfig
import dev.bastion.feature.login.R
import dev.bastion.app.data.ApiClient
import dev.bastion.app.data.AppSession
import dev.bastion.app.data.AuthClient
import dev.bastion.app.data.Messages
import dev.bastion.app.data.RepositoryException
import dev.bastion.app.data.SessionManager
import dev.bastion.app.data.UnreachableException
import dev.bastion.app.data.offline.OfflineStore
import kotlinx.coroutines.sync.withLock
import dev.bastion.app.data.SignedOutException
import dev.bastion.app.data.TokenStore
import dev.bastion.app.data.serverAddress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LoginState(
    val email: String = "",
    val password: String = "",
    val showPassword: Boolean = false,
    val server: String = "",
    val busy: Boolean = false,
    /** Looking for a remembered session: the form is not shown yet. */
    val restoring: Boolean = true,
    /** A remembered session exists but could not be renewed just now. */
    val canRetry: Boolean = false,
    val error: String? = null,
    /** Set once; the screen hands it on and calls [LoginViewModel.handedOn]. */
    val signedIn: AppSession? = null,
) {
    // The password stays out of anything that prints the state.
    override fun toString() = "LoginState(busy=$busy, restoring=$restoring)"
}

@HiltViewModel
class LoginViewModel @Inject constructor(
    application: Application,
    private val manager: SessionManager,
    private val cache: OfflineStore,
) : AndroidViewModel(application) {
    private val messages = Messages { getApplication<Application>().getString(it) }
    private val store = TokenStore(application)
    private val auth = AuthClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, messages)

    private val mutable = MutableStateFlow(LoginState(server = store.server ?: BuildConfig.API_URL))
    val state: StateFlow<LoginState> = mutable.asStateFlow()

    init {
        restore()
    }

    fun email(value: String) = mutable.update { it.copy(email = value, error = null) }
    fun password(value: String) = mutable.update { it.copy(password = value, error = null) }
    fun server(value: String) = mutable.update { it.copy(server = value, error = null) }
    fun togglePassword() = mutable.update { it.copy(showPassword = !it.showPassword) }

    fun restore() {
        val server = serverAddress(mutable.value.server)
        if (server == null) {
            mutable.update { it.copy(restoring = false) }
            return
        }
        mutable.update { it.copy(restoring = true, error = null) }
        viewModelScope.launch {
            val client = ApiClient(server, auth, store, messages, cache = cache)
            try {
                val session = manager.restoring.withLock {
                    manager.session ?: run {
                        // Someone remembered is let in at once, on what is saved; the
                        // token is renewed by the first read.
                        val user = cache.userOf(client.address)
                        val known = user != null &&
                            withContext(Dispatchers.IO) { store.load() } != null
                        if (known) client.resume(user!!)
                        if (known || client.restore()) {
                            AppSession(client).also { manager.session = it }
                        } else null
                    }
                }
                mutable.update {
                    it.copy(restoring = false, canRetry = false, signedIn = session)
                }
            } catch (e: UnreachableException) {
                // Without a server the app opens on what it saved for who was signed in.
                val user = cache.userOf(client.address)
                if (user != null) client.resume(user)
                mutable.update {
                    it.copy(restoring = false, canRetry = user == null,
                        error = if (user == null) e.message else null,
                        signedIn = if (user != null) AppSession(client) else null)
                }
            } catch (e: SignedOutException) {
                mutable.update { it.copy(restoring = false, canRetry = false, error = e.message) }
            } catch (e: RepositoryException) {
                mutable.update { it.copy(restoring = false, canRetry = true, error = e.message) }
            }
        }
    }

    fun signIn() {
        val form = mutable.value
        if (form.busy) return
        val server = serverAddress(form.server)
        val problem = when {
            form.email.isBlank() || form.password.isEmpty() -> R.string.login_error_missing
            server == null -> R.string.login_error_server
            else -> null
        }
        if (problem != null || server == null) {
            mutable.update { it.copy(error = problem?.let { id -> messages[id] }) }
            return
        }
        mutable.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val client = ApiClient(server, auth, store, messages, cache = cache)
            try {
                client.signIn(form.email.trim(), form.password)
                store.server = server
                mutable.update {
                    it.copy(busy = false, password = "", showPassword = false, canRetry = false,
                        signedIn = AppSession(client))
                }
            } catch (e: RepositoryException) {
                mutable.update { it.copy(busy = false, error = e.message) }
            }
        }
    }

    fun tryDemo() = mutable.update {
        it.copy(password = "", showPassword = false, error = null, signedIn = AppSession())
    }

    fun handedOn() = mutable.update { it.copy(signedIn = null) }
}
