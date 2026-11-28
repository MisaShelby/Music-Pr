package fr.offlinetune.library

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import fr.offlinetune.App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Measures the loudness of the whole library for ReplayGain, only while the phone is charging (Android runs the job
 * then, even with the app closed, and stops it when the phone is unplugged). One file at a time; resumes where it
 * stopped, since measured songs are skipped.
 */
class LoudnessJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val library = (application as App).library
        work = scope.launch {
            Thread.currentThread().priority = Thread.MIN_PRIORITY
            val todo = library.tracks.value.map { it.uri }.filter { library.loudness.get(it) == null }
            var done = 0
            for (uri in todo) {
                if (!isActive) break
                LoudnessMeasurer.measure(applicationContext, uri)?.let { library.loudness.put(uri, it) }
                if (++done % 20 == 0) withContext(Dispatchers.Main) { library.onLoudnessMeasured() }
            }
            withContext(Dispatchers.Main) {
                library.onLoudnessMeasured()
                // Went through the list: done. (Stopped early → onStopJob asks for a rerun; files added later or that
                // failed are planned again by the next library scan.)
                jobFinished(params, false)
            }
        }
        return true
    }

    /** Unplugged (or the system needs the resources): stop now, run again at the next charge. */
    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        (application as App).library.onLoudnessMeasured()
        return true
    }

    override fun onDestroy() { scope.coroutineContext[Job]?.cancel(); super.onDestroy() }
}

object LoudnessJob {
    private const val ID = 4201

    /** Asks Android to run the measurement at the next charge (no-op when already planned). */
    fun schedule(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (js.getPendingJob(ID) != null) return
        js.schedule(
            JobInfo.Builder(ID, ComponentName(context, LoudnessJobService::class.java))
                .setRequiresCharging(true)
                .setPersisted(true)
                .build(),
        )
    }

    fun cancel(context: Context) { context.getSystemService(JobScheduler::class.java)?.cancel(ID) }
}
