package net.vip.accounts

import android.app.Application
import android.content.Context
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.vip.accounts.data.AppDatabase
import net.vip.accounts.data.BackupService
import net.vip.accounts.data.LedgerRepository
import net.vip.accounts.data.Prefs
import net.vip.accounts.data.Scheduler
import net.vip.accounts.data.Seeder

class AppContainer(ctx: Context) {
    val db: AppDatabase = Room.databaseBuilder(ctx, AppDatabase::class.java, BackupService.DB_NAME).build()
    val repo = LedgerRepository(db)
    val prefs = Prefs(ctx)
    val backup = BackupService(ctx, this)
    val fontScale = mutableFloatStateOf(prefs.fontScale)
    val secureScreen = mutableStateOf(prefs.secureScreen)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** أي كتابة تنتظر انتهاء التهيئة الأولى (العملات والصندوق الرئيسي)، ثم تُولَّد العمليات المتكررة المستحقة. */
    val ready = scope.launch { Seeder.seedIfNeeded(db) }

    init {
        scope.launch { ready.join(); try { repo.runRecurring() } catch (e: Exception) { } }
        Scheduler.apply(ctx, prefs.autoBackup)
        Scheduler.scheduleRecurring(ctx)
    }
}

class VipApp : Application() {
    lateinit var container: AppContainer
    override fun onCreate() { super.onCreate(); container = AppContainer(this) }
}
