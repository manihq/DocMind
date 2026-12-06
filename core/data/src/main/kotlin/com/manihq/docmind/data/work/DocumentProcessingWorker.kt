package com.manihq.docmind.data.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.manihq.docmind.domain.ingestion.IngestionPipeline
import com.manihq.docmind.domain.ingestion.ProcessingScheduler
import com.manihq.docmind.domain.util.Outcome

/** Runs the ingestion pipeline for one document in the background, surviving process death. */
class DocumentProcessingWorker(
    context: Context,
    params: WorkerParameters,
    private val pipeline: IngestionPipeline,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_DOCUMENT_ID) ?: return Result.failure()
        // Failures are recorded on the document (status FAILED + reason) and retried by the user, not automatically.
        return when (pipeline.process(id)) {
            is Outcome.Success -> Result.success()
            is Outcome.Failure -> Result.failure()
        }
    }

    companion object {
        const val KEY_DOCUMENT_ID = "documentId"
        fun uniqueName(documentId: String) = "process-document-$documentId"
    }
}

class WorkManagerProcessingScheduler(private val workManager: WorkManager) : ProcessingScheduler {

    override fun enqueue(documentId: String) = schedule(documentId, ExistingWorkPolicy.KEEP)
    override fun retry(documentId: String) = schedule(documentId, ExistingWorkPolicy.REPLACE)
    override fun cancel(documentId: String) {
        workManager.cancelUniqueWork(DocumentProcessingWorker.uniqueName(documentId))
    }

    override fun cancelAll() {
        workManager.cancelAllWorkByTag(TAG)
    }

    /** Unique work per document: KEEP prevents duplicate indexing of the same document. */
    private fun schedule(documentId: String, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<DocumentProcessingWorker>()
            .setInputData(workDataOf(DocumentProcessingWorker.KEY_DOCUMENT_ID to documentId))
            .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build())
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork(DocumentProcessingWorker.uniqueName(documentId), policy, request)
    }

    companion object {
        const val TAG = "document-processing"
    }
}

/** Creates workers with their dependencies (WorkManager is initialised on demand with this factory). */
class DocMindWorkerFactory(private val pipeline: () -> IngestionPipeline) : WorkerFactory() {
    override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? =
        when (workerClassName) {
            DocumentProcessingWorker::class.java.name -> DocumentProcessingWorker(appContext, workerParameters, pipeline())
            else -> null
        }
}
