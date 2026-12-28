package org.piramalswasthya.sakhi.work

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.piramalswasthya.sakhi.base.BaseRepositoryTest
import org.piramalswasthya.sakhi.database.room.dao.ConsentDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.repositories.ConsentSyncRepo
import org.piramalswasthya.sakhi.repositories.ConsentSyncRepo.Outcome
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ConsentSyncWorkerTest : BaseRepositoryTest() {

    private val context: Context = mockk(relaxed = true)
    private val repo: ConsentSyncRepo = mockk(relaxed = true)
    private val consentDao: ConsentDao = mockk(relaxed = true)
    private val preferenceDao: PreferenceDao = mockk(relaxed = true)

    @Before
    fun stubs() {
        every { preferenceDao.getLoggedInUser() } returns mockk(relaxed = true)
        coEvery { consentDao.getConfigProjectId(any()) } returns 3
        coEvery { repo.pushConsents() } returns Outcome.DONE
        coEvery { repo.pullConsentStatus(any()) } returns Outcome.DONE
        mockkObject(WorkerUtils)
        every { WorkerUtils.triggerConsentSyncWorker(any(), any()) } just Runs
    }

    private fun worker(standalone: Boolean = false): ConsentSyncWorker {
        val params = mockk<WorkerParameters>(relaxed = true)
        every { params.runAttemptCount } returns 0
        every { params.inputData } returns workDataOf(ConsentSyncWorker.KEY_STANDALONE to standalone)
        return ConsentSyncWorker(context, params, repo, consentDao, preferenceDao)
    }

    @Test
    fun `workerName is stable`() {
        assertEquals("ConsentSyncWorker", worker().workerName)
    }

    @Test
    fun `runs push then getAll with the configured project and succeeds`() = runTest {
        val result = worker().doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        coVerify { repo.pushConsents() }
        coVerify { repo.pullConsentStatus(3) }
        verify(exactly = 0) { WorkerUtils.triggerConsentSyncWorker(any(), any()) }
    }

    @Test
    fun `getAll still runs when the push step throws`() = runTest {
        coEvery { repo.pushConsents() } throws IllegalStateException("boom")

        val result = worker().doWork()

        coVerify { repo.pullConsentStatus(any()) }
        assertTrue(result is ListenableWorker.Result.Failure)
    }

    @Test
    fun `in the push chain a temporary failure hands over instead of retrying`() = runTest {
        coEvery { repo.pullConsentStatus(any()) } returns Outcome.RETRY

        val result = worker(standalone = false).doWork()

        assertTrue("must not hold the push cycle open", result is ListenableWorker.Result.Success)
        verify { WorkerUtils.triggerConsentSyncWorker(context, false) }
    }

    @Test
    fun `a network error in the push chain also hands over`() = runTest {
        coEvery { repo.pushConsents() } throws IOException("offline")

        val result = worker(standalone = false).doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        verify { WorkerUtils.triggerConsentSyncWorker(context, false) }
    }

    @Test
    fun `the standalone run retries with backoff on a temporary failure`() = runTest {
        coEvery { repo.pushConsents() } returns Outcome.RETRY

        val result = worker(standalone = true).doWork()

        assertTrue(result is ListenableWorker.Result.Retry)
        verify(exactly = 0) { WorkerUtils.triggerConsentSyncWorker(any(), any()) }
    }

    @Test
    fun `a refused call fails with the worker name and both outcomes`() = runTest {
        coEvery { repo.pullConsentStatus(any()) } returns Outcome.FAILED

        val result = worker(standalone = true).doWork() as ListenableWorker.Result.Failure

        assertEquals("ConsentSyncWorker", result.outputData.getString("worker_name"))
        assertEquals("Consent sync failed (push=DONE, pull=FAILED)", result.outputData.getString("error"))
    }
}
