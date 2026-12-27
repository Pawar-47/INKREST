package com.inkrest.app.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.inkrest.app.InkrestApplication
import kotlinx.coroutines.CancellationException

/**
 * Durable multi-page recovery. WorkManager keeps the job alive across configuration
 * changes and process restarts; progress and cancellation are exposed to the UI.
 */
class RecoveryBatchWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val batchId = inputData.getString(KEY_BATCH_ID)
            ?: return Result.failure(IllegalArgumentException("Missing batch id"))
        val repository = (applicationContext as InkrestApplication)
            .container
            .documentRepository

        return try {
            val pending = repository.getBatchDocuments(batchId).filter { it.versions.isEmpty() }
            if (pending.isEmpty()) {
                setProgress(progressData(done = 0, total = 0, currentPage = 0))
                return Result.success()
            }

            val total = pending.size
            setProgress(
                progressData(
                    done = 0,
                    total = total,
                    currentPage = pending.first().pageIndex + 1,
                ),
            )
            var failed = 0
            pending.forEachIndexed { index, page ->
                val pageNumber = page.pageIndex + 1
                setProgress(progressData(done = index, total = total, currentPage = pageNumber))
                val result = repository.recoverDocument(page.id, useDiagnosisProfile = true)
                if (result.isFailure) {
                    val error = result.exceptionOrNull()
                    if (error is CancellationException) throw error
                    failed++
                }
                setProgress(
                    progressData(done = index + 1, total = total, currentPage = pageNumber),
                )
            }
            if (failed > 0) {
                Result.failure(IllegalStateException("$failed page(s) failed to recover"))
            } else {
                Result.success()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    companion object {
        const val KEY_BATCH_ID = "batch_id"
        const val KEY_PROGRESS_DONE = "progress_done"
        const val KEY_PROGRESS_TOTAL = "progress_total"
        const val KEY_CURRENT_PAGE = "current_page"
        private const val UNIQUE_WORK_PREFIX = "recovery-batch-"

        fun uniqueWorkName(batchId: String): String = "$UNIQUE_WORK_PREFIX$batchId"

        fun progressData(done: Int, total: Int, currentPage: Int): Data = workDataOf(
            KEY_PROGRESS_DONE to done,
            KEY_PROGRESS_TOTAL to total,
            KEY_CURRENT_PAGE to currentPage,
        )
    }
}
