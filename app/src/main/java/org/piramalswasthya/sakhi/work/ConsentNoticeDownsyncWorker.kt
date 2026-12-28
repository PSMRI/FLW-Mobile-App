package org.piramalswasthya.sakhi.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.repositories.ConsentRepo
import timber.log.Timber

/**
 * Downloads the DPDP consent configuration and the active consent notice of every language into
 * the local cache, so the consent screen works offline. Runs at every login and on manual sync.
 */
@HiltWorker
class ConsentNoticeDownsyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val consentRepo: ConsentRepo,
) : CoroutineWorker(appContext, params) {

    companion object {
        const val name = "ConsentNoticeDownsyncWorker"
        private const val MAX_ATTEMPTS = 5
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = NotificationCompat.Builder(
            applicationContext,
            applicationContext.getString(R.string.notification_sync_channel_id)
        ).setContentTitle("Data Sync").setContentText("Downloading consent notices")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setProgress(100, 0, true).setOngoing(true).build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ForegroundInfo(1013, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(1013, notification)
    }

    override suspend fun doWork(): Result {
        val outcome = try {
            consentRepo.downloadNotices()
        } catch (e: CancellationException) {
            // The work was stopped: let WorkManager see it, don't count it as a failed attempt.
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Consent notice download failed")
            ConsentRepo.DownloadResult.Failed(e.message ?: e.javaClass.simpleName)
        }
        return when (outcome) {
            ConsentRepo.DownloadResult.Success -> Result.success()

            is ConsentRepo.DownloadResult.Failed ->
                if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry()
                else Result.failure(
                    workDataOf(
                        BasePushWorker.KEY_WORKER_NAME to name,
                        BasePushWorker.KEY_ERROR to outcome.reason
                    )
                )
        }
    }
}
