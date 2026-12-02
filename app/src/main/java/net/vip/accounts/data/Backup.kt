package net.vip.accounts.data

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.vip.accounts.AppContainer
import net.vip.accounts.domain.BackupCrypto
import net.vip.accounts.domain.BackupException
import java.io.File

/** فحص نسخة قبل الاستعادة. */
data class BackupInfo(val meta: BackupCrypto.Meta, val dbBytes: ByteArray, val sizeBytes: Int)

class BackupService(private val ctx: Context, private val c: AppContainer) {
    companion object { const val DB_NAME = "vip_accounts.db"; const val SCHEMA = 1 }

    private val dbFile get() = ctx.getDatabasePath(DB_NAME)
    val backupDir: File get() = File(ctx.filesDir, "backups").also { it.mkdirs() }

    private fun appVersion() = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?" } catch (e: Exception) { "?" }

    /** نسخة كاملة متسقة: تفريغ WAL داخل الملف الرئيسي ثم نسخه. */
    suspend fun createBytes(password: String?): ByteArray = withContext(Dispatchers.IO) {
        c.ready.join()
        c.db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        val ledger = c.db.ledger(); val ref = c.db.ref()
        val entries = ledger.countAll()
        val accounts = c.db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM accounts").use { if (it.moveToFirst()) it.getInt(0) else 0 }
        val meta = BackupCrypto.Meta(System.currentTimeMillis(), appVersion(), SCHEMA, accounts, entries)
        BackupCrypto.seal(BackupCrypto.pack(dbFile.readBytes(), meta), password)
    }

    suspend fun writeTo(uri: Uri, password: String?) = withContext(Dispatchers.IO) {
        val bytes = createBytes(password)
        ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
        Prefs(ctx).lastBackupAt = System.currentTimeMillis()
    }

    /** نسخة تلقائية داخل مجلد التطبيق الخاص، مع الاحتفاظ بآخر 7. */
    suspend fun autoBackup(keep: Int = 7): File = withContext(Dispatchers.IO) {
        val f = File(backupDir, "auto-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ENGLISH).format(java.util.Date()) + ".vipbak")
        f.writeBytes(createBytes(null))
        Prefs(ctx).lastBackupAt = System.currentTimeMillis()
        backupDir.listFiles { x -> x.name.startsWith("auto-") }?.sortedByDescending { it.name }?.drop(keep)?.forEach { it.delete() }
        f
    }

    fun listLocal(): List<File> = backupDir.listFiles { x -> x.name.endsWith(".vipbak") }?.sortedByDescending { it.lastModified() } ?: emptyList()

    /** يقرأ الملف ويفكّ حمايته ويفحص قاعدة البيانات فحصًا كاملًا دون المساس بالبيانات الحالية. */
    suspend fun inspect(bytes: ByteArray, password: String?): BackupInfo = withContext(Dispatchers.IO) {
        val (meta, db) = BackupCrypto.unpack(BackupCrypto.open(bytes, password))
        if (meta.schema > SCHEMA) throw BackupException("النسخة من إصدار أحدث من التطبيق")
        val tmp = File(ctx.cacheDir, "inspect.db").also { it.delete() }
        tmp.writeBytes(db)
        try {
            val s = SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READONLY)
            s.use {
                val ok = it.rawQuery("PRAGMA integrity_check", null).use { c -> c.moveToFirst() && c.getString(0) == "ok" }
                if (!ok) throw BackupException("قاعدة البيانات في النسخة تالفة")
                for (t in listOf("accounts", "ledger_entries", "currencies", "cash_boxes"))
                    it.rawQuery("SELECT COUNT(*) FROM $t", null).use { c -> c.moveToFirst() }
            }
        } catch (e: BackupException) { throw e } catch (e: Exception) { throw BackupException("ملف النسخة لا يحتوي بيانات VIP صالحة") }
        finally { tmp.delete() }
        BackupInfo(meta, db, bytes.size)
    }

    /**
     * استعادة: 1) نسخة أمان من البيانات الحالية 2) إغلاق القاعدة 3) استبدال الملف 4) إعادة تشغيل التطبيق.
     * لا تُنفَّذ إلا بعد inspect ناجح وتأكيد المستخدم.
     */
    suspend fun restore(info: BackupInfo) = withContext(Dispatchers.IO) {
        val safety = File(backupDir, "before-restore-" + System.currentTimeMillis() + ".vipbak")
        safety.writeBytes(createBytes(null))
        c.db.close()
        File(dbFile.path + "-wal").delete(); File(dbFile.path + "-shm").delete()
        dbFile.writeBytes(info.dbBytes)
        withContext(Dispatchers.Main) { restart() }
    }

    private fun restart() {
        val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(i)
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}

object Share {
    fun uriFor(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)

    fun send(ctx: Context, f: File, mime: String, title: String) {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = mime; putExtra(Intent.EXTRA_STREAM, uriFor(ctx, f)); putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(i, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    fun exportsDir(ctx: Context) = File(ctx.cacheDir, "exports").also { it.mkdirs() }
}
