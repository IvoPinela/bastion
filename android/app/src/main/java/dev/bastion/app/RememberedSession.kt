package dev.bastion.app

import android.content.Context
import dev.bastion.app.data.ApiClient
import dev.bastion.app.data.AppSession
import dev.bastion.app.data.AuthClient
import dev.bastion.app.data.Messages
import dev.bastion.app.data.SessionManager
import dev.bastion.app.data.TokenStore
import dev.bastion.app.data.offline.OfflineStore
import dev.bastion.core.network.BuildConfig
import kotlinx.coroutines.sync.withLock

/** For the background jobs: the session in use, or the remembered one. */
internal suspend fun rememberedSession(
    context: Context, manager: SessionManager, cache: OfflineStore,
): AppSession? = manager.restoring.withLock {
    manager.session?.let { return@withLock it }
    val store = TokenStore(context)
    val server = store.server ?: return@withLock null
    val messages = Messages { context.getString(it) }
    val auth = AuthClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, messages)
    val client = ApiClient(server, auth, store, messages, cache = cache)
    if (!client.restore()) return@withLock null
    AppSession(client).also { manager.session = it }
}
