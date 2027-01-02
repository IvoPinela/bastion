package dev.bastion.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import dagger.hilt.android.AndroidEntryPoint
import dev.bastion.app.data.AgendaRepository
import dev.bastion.app.data.ApiAgendaRepository
import dev.bastion.app.data.ApiClient
import dev.bastion.app.data.AppSession
import dev.bastion.app.data.AuthClient
import dev.bastion.app.data.DemoAgendaRepository
import dev.bastion.app.data.Messages
import dev.bastion.app.data.SessionManager
import dev.bastion.app.data.TokenStore
import dev.bastion.app.data.finance.ApiHouseFinanceRepository
import dev.bastion.app.data.finance.DemoHouseFinanceRepository
import dev.bastion.app.data.finance.HouseFinanceRepository
import dev.bastion.app.data.security.securityRepository
import dev.bastion.core.network.BuildConfig
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val JOB = 1
private const val CHANNEL = "reminders"
private const val SOON_DAYS = 7L
private const val ALIKE = 70

/**
 * Twice a day, asks the owner's own computer for deadlines and for new homes like theirs,
 * and shows each one once. Nothing goes through an outside notification service.
 */
@AndroidEntryPoint
class CheckJob : JobService() {
    @Inject lateinit var manager: SessionManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            var failed = false
            try {
                session()?.let { check(it) }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true // The computer may be off: the next round tries again.
            }
            jobFinished(params, failed)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }

    private suspend fun session(): AppSession? {
        manager.session?.let { return it }
        val store = TokenStore(applicationContext)
        val server = store.server ?: return null
        val messages = Messages { getString(it) }
        val auth = AuthClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, messages)
        val client = ApiClient(server, auth, store, messages)
        if (!client.restore()) return null
        return AppSession(client).also { manager.session = it }
    }

    /** Before the owner allows them, nothing must be counted as already told. */
    private fun allowed() = Build.VERSION.SDK_INT < 33 ||
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

    private suspend fun check(session: AppSession) {
        if (!allowed()) return
        val agenda: AgendaRepository = session.keep("agenda") {
            session.client?.let { ApiAgendaRepository(it) } ?: DemoAgendaRepository()
        }
        val homes: HouseFinanceRepository = session.keep("finance-house") {
            session.client?.let { ApiHouseFinanceRepository(it) } ?: DemoHouseFinanceRepository()
        }
        val network = session.securityRepository()
        val kept = getSharedPreferences("notified", MODE_PRIVATE)
        val seen = kept.getStringSet("keys", emptySet()).orEmpty()
        val now = mutableSetOf<String>()
        val date = DateTimeFormatter.ofPattern("dd/MM")
        val limit = LocalDate.now().plusDays(SOON_DAYS)

        for (house in session.tenants.houses()) {
            agenda.alerts(house.id).filter { it.due <= limit }.forEach { alert ->
                val key = "due|${house.id}|${alert.kind}|${alert.due}|${alert.subject}"
                now += key
                if (key !in seen) {
                    val title = getString(
                        when (alert.kind) {
                            "rent" -> R.string.notify_rent
                            "contract_end" -> R.string.notify_contract
                            "certificate" -> R.string.notify_certificate
                            "imi" -> R.string.notify_imi
                            else -> R.string.notify_deadline
                        },
                    )
                    show(key, title, listOf(alert.subject, alert.due.format(date), house.name)
                        .filter { it.isNotEmpty() }.joinToString(" · "))
                }
            }
            // Only a count is shown: names on the network are not to be trusted.
            val open = try {
                network.alerts(house.id, false, null)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            val warnings = open.map { "net|${house.id}|${it.id}" }
            now += warnings
            val fresh = warnings.count { it !in seen }
            if (fresh > 0) {
                show("network|${house.id}", getString(R.string.notify_network),
                    resources.getQuantityString(R.plurals.notify_network_text, fresh, fresh,
                        house.name))
            }
            // A home the owner only views has no search: that is not a failure.
            val alike = try {
                homes.similar(house.id, "sale", false).listings
                    .filter { (it.match ?: 0) >= ALIKE }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            val keys = alike.map { "home|${house.id}|${it.id}" }
            now += keys
            val new = keys.count { it !in seen }
            if (new > 0) {
                show("homes|${house.id}", getString(R.string.notify_homes),
                    resources.getQuantityString(R.plurals.notify_homes_text, new, new, house.name))
            }
        }
        kept.edit().putStringSet("keys", now).apply()
    }

    private fun show(key: String, title: String, text: String) {
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel(
            CHANNEL, getString(R.string.notify_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        notifications.notify(
            key.hashCode(),
            Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(title)
                .setContentText(text)
                // The names of tenants stay off the lock screen.
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(JOB) != null) return
            scheduler.schedule(
                JobInfo.Builder(JOB, ComponentName(context, CheckJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(12 * 60 * 60 * 1000L)
                    .setPersisted(true)
                    .build(),
            )
        }
    }
}
