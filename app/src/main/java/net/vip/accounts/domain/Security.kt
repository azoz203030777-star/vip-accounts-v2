package net.vip.accounts.domain

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object PinHash {
    private fun pbkdf2(pin: String, salt: ByteArray, iter: Int = 60_000): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, iter, 256)).encoded

    fun newSalt(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }
    fun hash(pin: String, salt: ByteArray): String = pbkdf2(pin, salt).joinToString("") { "%02x".format(it) }
    fun verify(pin: String, salt: ByteArray, expectedHex: String): Boolean =
        MessageDigest.isEqual(hash(pin, salt).toByteArray(), expectedHex.toByteArray())
    fun valid(pin: String) = pin.length in 4..8 && pin.all { it in '0'..'9' }

    /** تأخير بعد المحاولات الخاطئة المتتالية (مللي ثانية). */
    fun lockoutMillis(failed: Int): Long = when {
        failed < 5 -> 0
        failed < 8 -> 30_000
        failed < 10 -> 120_000
        else -> 600_000
    }
}

class BackupException(message: String) : Exception(message)

/** حاوية النسخة الاحتياطية: VIPBK1 + علم التشفير + (ملح + IV) + البيانات (zip فيه vip.db وmeta.json). */
object BackupCrypto {
    private val MAGIC = "VIPBK1".toByteArray()
    private const val ITER = 120_000

    data class Meta(val createdAt: Long, val appVersion: String, val schema: Int, val accounts: Int, val entries: Int)

    fun pack(db: ByteArray, meta: Meta): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            z.putNextEntry(ZipEntry("meta.json"))
            z.write("""{"createdAt":${meta.createdAt},"appVersion":"${meta.appVersion}","schema":${meta.schema},"accounts":${meta.accounts},"entries":${meta.entries}}""".toByteArray())
            z.closeEntry()
            z.putNextEntry(ZipEntry("vip.db")); z.write(db); z.closeEntry()
        }
        return bos.toByteArray()
    }

    fun unpack(zip: ByteArray): Pair<Meta, ByteArray> {
        var db: ByteArray? = null; var metaTxt: String? = null
        try {
            ZipInputStream(ByteArrayInputStream(zip)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val data = z.readBytes()
                    if (e.name == "vip.db") db = data else if (e.name == "meta.json") metaTxt = String(data)
                }
            }
        } catch (e: Exception) { throw BackupException("الملف تالف أو ليس نسخة احتياطية صالحة") }
        val d = db ?: throw BackupException("الملف لا يحتوي قاعدة بيانات")
        val m = metaTxt ?: throw BackupException("الملف لا يحتوي بيانات النسخة")
        fun num(k: String) = Regex("\"$k\":(\\d+)").find(m)?.groupValues?.get(1)?.toLong() ?: 0L
        val ver = Regex("\"appVersion\":\"([^\"]*)\"").find(m)?.groupValues?.get(1) ?: "?"
        return Meta(num("createdAt"), ver, num("schema").toInt(), num("accounts").toInt(), num("entries").toInt()) to d
    }

    fun isEncrypted(file: ByteArray): Boolean = hasMagic(file) && file[MAGIC.size].toInt() == 1
    fun hasMagic(file: ByteArray) = file.size > MAGIC.size + 1 && file.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    fun seal(zip: ByteArray, password: String?): ByteArray {
        val out = ByteArrayOutputStream(); out.write(MAGIC)
        if (password.isNullOrEmpty()) { out.write(0); out.write(zip); return out.toByteArray() }
        out.write(1)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        out.write(salt); out.write(iv); out.write(c.doFinal(zip))
        return out.toByteArray()
    }

    /** يفك الغلاف. كلمة مرور خاطئة أو ملف معدّل => BackupException. */
    fun open(file: ByteArray, password: String?): ByteArray {
        if (!hasMagic(file)) throw BackupException("هذا الملف ليس نسخة احتياطية من برنامج VIP")
        val off = MAGIC.size + 1
        if (file[MAGIC.size].toInt() == 0) return file.copyOfRange(off, file.size)
        if (password.isNullOrEmpty()) throw BackupException("النسخة محمية بكلمة مرور")
        if (file.size < off + 28) throw BackupException("الملف تالف")
        val salt = file.copyOfRange(off, off + 16); val iv = file.copyOfRange(off + 16, off + 28)
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
            c.doFinal(file, off + 28, file.size - off - 28)
        } catch (e: Exception) { throw BackupException("كلمة المرور غير صحيحة أو الملف تالف") }
    }

    private fun key(pw: String, salt: ByteArray) = SecretKeySpec(
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pw.toCharArray(), salt, ITER, 256)).encoded, "AES")
}
