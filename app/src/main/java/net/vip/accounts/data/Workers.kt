package net.vip.accounts.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import net.vip.accounts.VipApp
import java.util.concurrent.TimeUnit

class AutoBackupWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = try {
        val c = (applicationContext as VipApp).container
        BackupService(applicationContext, c).autoBackup(); Result.success()
    } catch (e: Exception) { Result.retry() }
}

class RecurringWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = try {
        val c = (applicationContext as VipApp).container
        c.ready.join(); c.repo.runRecurring(); Result.success()
    } catch (e: Exception) { Result.retry() }
}

object Scheduler {
    fun apply(ctx: Context, autoBackup: String) {
        val wm = WorkManager.getInstance(ctx)
        when (autoBackup) {
            "daily" -> wm.enqueueUniquePeriodicWork("auto_backup", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS).build())
            "weekly" -> wm.enqueueUniquePeriodicWork("auto_backup", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<AutoBackupWorker>(7, TimeUnit.DAYS).build())
            else -> wm.cancelUniqueWork("auto_backup")
        }
    }
    fun scheduleRecurring(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("recurring", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<RecurringWorker>(1, TimeUnit.DAYS).build())
    }
}
