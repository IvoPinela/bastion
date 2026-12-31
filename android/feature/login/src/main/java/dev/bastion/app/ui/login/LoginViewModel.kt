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
import dev.bastion.app.data.SignedOutException
import dev.bastion.app.data.TokenStore
import dev.bastion.app.data.serverAddress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
class LoginViewModel @Inject constructor(application: Application) :
    AndroidViewModel(application) {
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
            val client = ApiClient(server, auth, store, messages)
            try {
                val found = client.restore()
                mutable.update {
                    it.copy(restoring = false, canRetry = false,
                        signedIn = if (found) AppSession(client) else null)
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
            val client = ApiClient(server, auth, store, messages)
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
