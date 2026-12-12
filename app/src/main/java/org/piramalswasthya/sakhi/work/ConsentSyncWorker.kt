package org.piramalswasthya.sakhi.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import org.piramalswasthya.sakhi.database.room.dao.ConsentDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.model.ConsentContext
import org.piramalswasthya.sakhi.repositories.ConsentSyncRepo
import org.piramalswasthya.sakhi.repositories.ConsentSyncRepo.Outcome
import timber.log.Timber
import java.io.IOException

/**
 * DPDP consent sync (FLW-1263):
 * 1. uploads voice clips and sends consents (APIs 6 and 20);
 * 2. downloads consent changes for the ASHA's beneficiaries (API 21).
 * Each step runs even if the other one fails.
 *
 * It runs once in the push chain, after the beneficiary push. There it never asks WorkManager to
 * retry: a retry would keep the whole push cycle open for minutes, and SyncGateWorker starts no
 * new cycle while one is open. Instead, a temporary failure hands over to a standalone run
 * ([WorkerUtils.triggerConsentSyncWorker]), which retries with backoff on its own.
 */
@HiltWorker
class ConsentSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val consentSyncRepo: ConsentSyncRepo,
    private val consentDao: ConsentDao,
    override val preferenceDao: PreferenceDao,
) : BasePushWorker(appContext, params) {

    companion object {
        /** Set on the standalone run; absent when the worker runs inside the push chain. */
        const val KEY_STANDALONE = "consent_sync_standalone"
    }

    override val workerName = "ConsentSyncWorker"

    override suspend fun doSyncWork(): Result {
        val standalone = inputData.getBoolean(KEY_STANDALONE, false)
        val push = runStep("push") { consentSyncRepo.pushConsents() }
        val pull = runStep("pull") {
            consentSyncRepo.pullConsentStatus(consentDao.getConfigProjectId(ConsentContext.REGISTRATION))
        }
        Timber.d("[$workerName] standalone=$standalone push=$push pull=$pull")

        if (push == Outcome.RETRY || pull == Outcome.RETRY) {
            if (standalone) return Result.retry()
            WorkerUtils.triggerConsentSyncWorker(applicationContext)
        }
        return if (push == Outcome.FAILED || pull == Outcome.FAILED) {
            Result.failure(
                workDataOf(KEY_WORKER_NAME to workerName, KEY_ERROR to "Consent sync failed (push=$push, pull=$pull)")
            )
        } else Result.success()
    }

    /** Runs one step; a network error means "try later", any other error fails only that step. */
    private suspend fun runStep(name: String, step: suspend () -> Outcome): Outcome = try {
        step()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Timber.w(e, "[$workerName] $name: network error")
        Outcome.RETRY
    } catch (e: Exception) {
        Timber.e(e, "[$workerName] $name failed")
        Outcome.FAILED
    }
}
