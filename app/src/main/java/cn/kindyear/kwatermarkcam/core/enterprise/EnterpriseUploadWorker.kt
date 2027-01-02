package cn.kindyear.kwatermarkcam.core.enterprise

import android.content.Context
import androidx.work.*
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

internal fun scheduleUploads(context: Context) {
    val constraints =
        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    val manager = WorkManager.getInstance(context)
    manager.enqueueUniqueWork(
        "kwc-enterprise-upload",
        ExistingWorkPolicy.KEEP,
        OneTimeWorkRequestBuilder<EnterpriseUploadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build(),
    )
    manager.enqueueUniquePeriodicWork(
        "kwc-enterprise-upload-periodic",
        ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<EnterpriseUploadWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build(),
    )
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface EnterpriseAccess {
    fun enterprise(): EnterpriseRepository
    fun database(): cn.kindyear.kwatermarkcam.core.database.AppDatabase
}

class EnterpriseUploadWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        try {
            val repository =
                EntryPointAccessors.fromApplication(
                        applicationContext,
                        EnterpriseAccess::class.java,
                    )
                    .enterprise()
            if (!repository.state.value.activated || !repository.hasQueuedWork()) Result.success()
            else {
                runCatching { repository.synchronize() }
                if (repository.uploadPending(background = true)) Result.success() else Result.retry()
            }
        } catch (_: Exception) {
            Result.retry()
        }
}
