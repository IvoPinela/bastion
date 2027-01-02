package dev.bastion.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.bastion.app.data.SessionManager
import dev.bastion.app.data.offline.OfflineStore
import dev.bastion.app.data.offline.Outbox
import dev.bastion.app.data.offline.SendScheduler
import dev.bastion.app.data.offline.expenseSender
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val JOB = 2
private const val FIRST_RETRY_MILLIS = 30_000L

/** Sends the expenses that waited for a connection, also with the app closed. */
@AndroidEntryPoint
class SendJob : JobService() {
    @Inject lateinit var manager: SessionManager
    @Inject lateinit var outbox: Outbox
    @Inject lateinit var cache: OfflineStore

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            val again = try {
                val session = rememberedSession(applicationContext, manager, cache)
                val owner = session?.client?.owner
                // Signed out: nothing to send until the next sign-in.
                owner != null && !outbox.flush(owner, session.expenseSender())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                true // Most likely no server yet: Android tries again later.
            }
            jobFinished(params, again)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }
}

/** A job that waits for a network and is kept across restarts of the phone. */
class JobSendScheduler @Inject constructor(@ApplicationContext private val context: Context) :
    SendScheduler {
    override fun schedule() {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(JOB) != null) return
        scheduler.schedule(
            JobInfo.Builder(JOB, ComponentName(context, SendJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(FIRST_RETRY_MILLIS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(true)
                .build(),
        )
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface SendModule {
    @Binds
    fun scheduler(implementation: JobSendScheduler): SendScheduler
}
