package net.vip.accounts.domain

import java.time.LocalDate

enum class Freq(val code: String, val ar: String) {
    DAILY("daily", "يوميًا"), WEEKLY("weekly", "أسبوعيًا"), MONTHLY("monthly", "شهريًا"), YEARLY("yearly", "سنويًا");
    companion object { fun of(code: String) = entries.firstOrNull { it.code == code } ?: MONTHLY }
}

object Recurrence {
    /**
     * كل تواريخ الاستحقاق من البداية حتى [upTo] (شاملة). الحساب دائمًا من تاريخ البداية الأصلي
     * (فالشهري من 31 يقع في آخر يوم من الأشهر القصيرة ثم يعود إلى 31)، وهو حتمي: نفس المدخلات تعطي نفس القائمة،
     * فإعادة التشغيل لا تنتج عمليات جديدة (الفهرس الفريد في قاعدة البيانات يمنع التكرار أيضًا).
     */
    fun dueDates(start: LocalDate, end: LocalDate?, freq: Freq, upTo: LocalDate, limit: Int = 4000): List<LocalDate> {
        val last = if (end != null && end < upTo) end else upTo
        val out = ArrayList<LocalDate>()
        var n = 0L
        while (out.size < limit) {
            val d = when (freq) {
                Freq.DAILY -> start.plusDays(n)
                Freq.WEEKLY -> start.plusWeeks(n)
                Freq.MONTHLY -> start.plusMonths(n)
                Freq.YEARLY -> start.plusYears(n)
            }
            if (d > last) break
            out += d; n++
        }
        return out
    }
}
