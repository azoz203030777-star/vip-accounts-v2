package net.vip.accounts.data

import android.content.Context
import net.vip.accounts.domain.PinHash

/** إعدادات خفيفة محلية. لا تُخزَّن أي بيانات مالية هنا. */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("vip_prefs", Context.MODE_PRIVATE)

    var autoBackup: String get() = p.getString("autoBackup", "off")!!; set(v) { p.edit().putString("autoBackup", v).apply() } // off|daily|weekly
    var secureScreen: Boolean get() = p.getBoolean("secureScreen", false); set(v) { p.edit().putBoolean("secureScreen", v).apply() }
    var biometric: Boolean get() = p.getBoolean("biometric", false); set(v) { p.edit().putBoolean("biometric", v).apply() }
    var fontScale: Float get() = p.getFloat("fontScale", 1.0f); set(v) { p.edit().putFloat("fontScale", v).apply() }
    var lastBackupAt: Long get() = p.getLong("lastBackupAt", 0); set(v) { p.edit().putLong("lastBackupAt", v).apply() }
    var failedPins: Int get() = p.getInt("failedPins", 0); set(v) { p.edit().putInt("failedPins", v).apply() }
    var lockedUntil: Long get() = p.getLong("lockedUntil", 0); set(v) { p.edit().putLong("lockedUntil", v).apply() }

    val hasPin get() = p.contains("pinHash")

    fun setPin(pin: String) {
        val salt = PinHash.newSalt()
        p.edit().putString("pinSalt", salt.joinToString("") { "%02x".format(it) }).putString("pinHash", PinHash.hash(pin, salt)).apply()
    }
    fun clearPin() { p.edit().remove("pinSalt").remove("pinHash").putBoolean("biometric", false).apply() }

    /** يتحقق من PIN ويطبّق تأخيرًا بعد المحاولات الخاطئة. يرجع null عند النجاح أو رسالة الخطأ. */
    fun checkPin(pin: String, now: Long = System.currentTimeMillis()): String? {
        if (now < lockedUntil) return "حاول بعد ${((lockedUntil - now) / 1000) + 1} ثانية"
        val salt = p.getString("pinSalt", null)?.chunked(2)?.map { it.toInt(16).toByte() }?.toByteArray() ?: return null
        return if (PinHash.verify(pin, salt, p.getString("pinHash", "")!!)) { failedPins = 0; null } else {
            failedPins += 1; lockedUntil = now + PinHash.lockoutMillis(failedPins); "الرمز غير صحيح"
        }
    }
}
