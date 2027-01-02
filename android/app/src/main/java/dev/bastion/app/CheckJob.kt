package dev.bastion.app

import dev.bastion.app.domain.dayText
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import dev.bastion.app.data.AgendaRepository
import dev.bastion.app.data.ApiAgendaRepository
import dev.bastion.app.data.AppSession
import dev.bastion.app.data.DemoAgendaRepository
import dev.bastion.app.data.FreshOnly
import dev.bastion.app.data.offline.OfflineStore
import dev.bastion.app.data.SessionManager
import dev.bastion.app.data.finance.ApiHouseFinanceRepository
import dev.bastion.app.data.finance.DemoHouseFinanceRepository
import dev.bastion.app.data.finance.HouseFinanceRepository
import dev.bastion.app.data.security.securityRepository
import dev.bastion.app.data.NotifyPrefs
import dev.bastion.app.data.WidgetFigure
import dev.bastion.app.data.finance.ApiBudgetRepository
import dev.bastion.app.data.finance.BudgetRepository
import dev.bastion.app.data.finance.DemoBudgetRepository
import dev.bastion.app.domain.Candidate
import dev.bastion.app.domain.NotifyKind
import dev.bastion.app.domain.decide
import dev.bastion.app.domain.dueSoon
import dev.bastion.app.domain.finance.spending
import dev.bastion.app.domain.nearlySpent
import dev.bastion.app.domain.notifyKind
import dev.bastion.feature.finance.R as FinanceR
import dev.bastion.feature.home.R as HomeR
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val JOB = 1
private const val NOTIFIED = "notified"
private const val ALIKE = 70

/**
 * Twice a day, asks the owner's own computer for deadlines and for new homes like theirs,
 * and shows each one once. Nothing goes through an outside notification service.
 */
@AndroidEntryPoint
class CheckJob : JobService() {
    @Inject lateinit var manager: SessionManager
    @Inject lateinit var cache: OfflineStore

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            var failed = false
            try {
                rememberedSession(applicationContext, manager, cache)?.let {
                    // Reminders come from the server now, never from saved answers.
                    withContext(FreshOnly) { check(it) }
                }
            } catch (e: CancellationException) {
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

    /** One notification to post; [count] adds up news that share it. */
    private class News(val id: String, val title: String, val text: (count: Int) -> String)

    /** Null when it could not be read: what was told before is then kept. */
    private suspend fun <T> orNull(read: suspend () -> T): T? = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun check(session: AppSession) {
        val prefs = NotifyPrefs(this)
        val on = prefs.enabled()
        val budgets: BudgetRepository = session.keep("finance-budget") {
            session.client?.let { ApiBudgetRepository(it) } ?: DemoBudgetRepository()
        }
        val month = YearMonth.now()
        val budget = if (NotifyKind.LIMITS in on || prefs.amountOnWidget) {
            orNull { budgets.budget() }
        } else {
            null
        }
        if (budget != null) {
            currentCoroutineContext().ensureActive()
            WidgetFigure(this).save(
                spending(budget, month.toString()).fold(BigDecimal.ZERO) { sum, row -> sum + row.second },
            )
            QuickExpenseWidget.refresh(this)
        }
        if (!mayNotify()) return
        val agenda: AgendaRepository = session.keep("agenda") {
            session.client?.let { ApiAgendaRepository(it) } ?: DemoAgendaRepository()
        }
        val homes: HouseFinanceRepository = session.keep("finance-house") {
            session.client?.let { ApiHouseFinanceRepository(it) } ?: DemoHouseFinanceRepository()
        }
        val network = session.securityRepository()
        val kept = getSharedPreferences(NOTIFIED, MODE_PRIVATE)
        val seen = kept.getStringSet("keys", emptySet()).orEmpty()
        val found = mutableListOf<Candidate>()
        val news = mutableMapOf<String, News>()
        val unread = mutableListOf<String>()
        fun add(key: String, kind: NotifyKind, item: News) {
            found += Candidate(key, kind)
            news[key] = item
        }
        val today = LocalDate.now()

        if (budget == null) {
            unread += "limit|"
        } else {
            for (near in nearlySpent(budget, month)) {
                val key = "limit|$month|${near.category}"
                add(key, NotifyKind.LIMITS, News(key, getString(R.string.notify_limit)) {
                    getString(R.string.notify_limit_text, getString(categoryName(near.category)),
                        near.percent)
                })
            }
        }

        for (house in session.tenants.houses()) {
            agenda.alerts(house.id).filter { dueSoon(it, today) }.forEach { alert ->
                val kind = notifyKind(alert)
                val key = "due|${house.id}|${alert.kind}|${alert.due}|${alert.subject}"
                val title = getString(
                    when {
                        kind == NotifyKind.INSURANCE -> R.string.notify_insurance
                        alert.kind == "rent" -> R.string.notify_rent
                        alert.kind == "contract_end" -> R.string.notify_contract
                        alert.kind == "certificate" -> R.string.notify_certificate
                        alert.kind == "imi" -> R.string.notify_imi
                        else -> R.string.notify_deadline
                    },
                )
                // Never the amount.
                add(key, kind, News(key, title) {
                    listOf(alert.subject, dayText(alert.due), house.name)
                        .filter { it.isNotEmpty() }.joinToString(" · ")
                })
            }
            // Only a count is shown: names on the network are not to be trusted.
            val open = if (NotifyKind.NETWORK in on) {
                orNull { network.alerts(house.id, false, null) }
            } else {
                null
            }
            if (open == null) unread += "net|${house.id}|"
            val warning = News("network|${house.id}", getString(R.string.notify_network)) {
                resources.getQuantityString(R.plurals.notify_network_text, it, it, house.name)
            }
            open.orEmpty().forEach { add("net|${house.id}|${it.id}", NotifyKind.NETWORK, warning) }
            // A home the owner only views has no search: that is not a failure.
            val alike = if (NotifyKind.HOMES in on) {
                orNull { homes.similar(house.id, "sale", false).listings }
            } else {
                null
            }
            if (alike == null) unread += "home|${house.id}|"
            val homesLike = News("homes|${house.id}", getString(R.string.notify_homes)) {
                resources.getQuantityString(R.plurals.notify_homes_text, it, it, house.name)
            }
            alike.orEmpty().filter { (it.match ?: 0) >= ALIKE }
                .forEach { add("home|${house.id}|${it.id}", NotifyKind.HOMES, homesLike) }
        }
        val told = decide(found, seen, on, unread)
        // Signing out cancels the job: nothing may appear or be kept after that.
        currentCoroutineContext().ensureActive()
        told.show.mapNotNull(news::get).groupBy { it.id }.forEach { (id, items) ->
            showReminder(
                id.hashCode(), items.first().title, items.first().text(items.size),
                Intent(this, MainActivity::class.java),
            )
        }
        kept.edit().putStringSet("keys", told.remember).apply()
    }

    private fun categoryName(key: String) = when (key) {
        "food" -> HomeR.string.home_cat_food
        "house" -> HomeR.string.home_cat_house
        "bills" -> HomeR.string.home_cat_bills
        "transport" -> HomeR.string.home_cat_transport
        "health" -> HomeR.string.home_cat_health
        "leisure" -> HomeR.string.home_cat_leisure
        "shopping" -> HomeR.string.home_cat_shopping
        "electricity" -> FinanceR.string.finance_bill_electricity
        "water" -> FinanceR.string.finance_sub_water
        "gas" -> FinanceR.string.finance_bill_gas
        "internet" -> FinanceR.string.finance_sub_telecom
        "gym" -> FinanceR.string.finance_bill_gym
        "netflix" -> FinanceR.string.finance_bill_netflix
        "spotify" -> FinanceR.string.finance_bill_spotify
        "ai" -> FinanceR.string.finance_bill_ai
        else -> HomeR.string.home_cat_other
    }

    companion object {
        /** On sign-out: no more checks, and nothing of that account left on the phone. */
        fun clear(context: Context) {
            context.getSystemService(JobScheduler::class.java).cancel(JOB)
            context.getSystemService(NotificationManager::class.java).cancelAll()
            context.getSharedPreferences(NOTIFIED, Context.MODE_PRIVATE).edit().clear().apply()
            WidgetFigure(context).clear()
            QuickExpenseWidget.refresh(context)
        }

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
