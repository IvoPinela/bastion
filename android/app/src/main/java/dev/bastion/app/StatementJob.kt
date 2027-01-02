package dev.bastion.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.bastion.app.data.NotifyPrefs
import dev.bastion.app.data.SessionManager
import dev.bastion.app.data.finance.ApiBudgetRepository
import dev.bastion.app.data.finance.BudgetRepository
import dev.bastion.app.data.offline.OfflineStore
import dev.bastion.app.data.statement.STATEMENT_NOTICE
import dev.bastion.app.data.statement.StatementInbox
import dev.bastion.app.data.statement.StatementReading
import dev.bastion.app.data.statement.StatementScheduler
import dev.bastion.app.domain.NotifyKind
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val JOB = 3
internal const val ACTION_OPEN_STATEMENT = "dev.bastion.app.OPEN_STATEMENT"

/** Reads the waiting screenshot of a statement, and says when it can be checked. */
@AndroidEntryPoint
class StatementJob : JobService() {
    @Inject lateinit var manager: SessionManager
    @Inject lateinit var cache: OfflineStore
    @Inject lateinit var inbox: StatementInbox

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            val result = try {
                val session = rememberedSession(applicationContext, manager, cache)
                val client = session?.client
                val owner = client?.owner
                if (client == null || owner == null) {
                    inbox.clear() // Signed out.
                    null
                } else {
                    val budgets: BudgetRepository =
                        session.keep("finance-budget") { ApiBudgetRepository(client) }
                    inbox.run(owner) { budgets.readImage(it).orEmpty() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                inbox.failed(e.message.orEmpty())
            }
            // A job that was stopped or replaced must not announce anything.
            ensureActive()
            result?.let(::tell)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }

    private fun tell(result: StatementReading) {
        if (!NotifyPrefs(this).isOn(NotifyKind.STATEMENTS) || !mayNotify()) return
        val ready = result is StatementReading.Ready
        showReminder(
            STATEMENT_NOTICE,
            getString(if (ready) R.string.statement_ready else R.string.statement_failed),
            getString(R.string.statement_open),
            Intent(this, MainActivity::class.java).setAction(ACTION_OPEN_STATEMENT),
        )
    }
}

class JobStatementScheduler @Inject constructor(@ApplicationContext private val context: Context) :
    StatementScheduler {
    private val jobs get() = context.getSystemService(JobScheduler::class.java)

    override fun schedule() {
        jobs.schedule(
            JobInfo.Builder(JOB, ComponentName(context, StatementJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build(),
        )
    }

    override fun cancel() {
        jobs.cancel(JOB)
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface StatementModule {
    @Binds
    fun scheduler(implementation: JobStatementScheduler): StatementScheduler
}
