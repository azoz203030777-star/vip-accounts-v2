package net.vip.accounts.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class Preset(val ar: String) { TODAY("اليوم"), WEEK("الأسبوع"), MONTH("الشهر"), YEAR("السنة"), ALL("الكل"), CUSTOM("مخصص") }

object Periods {
    private fun start(d: LocalDate, z: ZoneId) = d.atStartOfDay(z).toInstant().toEpochMilli()
    private fun endOf(d: LocalDate, z: ZoneId) = d.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli() - 1

    /** نطاق الفترة (من، إلى) بالمللي ثانية. الأسبوع يبدأ السبت. ALL و CUSTOM يرجعان null. */
    fun range(p: Preset, now: Long, z: ZoneId = ZoneId.systemDefault()): Pair<Long?, Long?> {
        val today = Instant.ofEpochMilli(now).atZone(z).toLocalDate()
        return when (p) {
            Preset.TODAY -> start(today, z) to endOf(today, z)
            Preset.WEEK -> { val s = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY)); start(s, z) to endOf(s.plusDays(6), z) }
            Preset.MONTH -> start(today.withDayOfMonth(1), z) to endOf(today.withDayOfMonth(today.lengthOfMonth()), z)
            Preset.YEAR -> start(today.withDayOfYear(1), z) to endOf(today.withDayOfYear(today.lengthOfYear()), z)
            Preset.ALL, Preset.CUSTOM -> null to null
        }
    }
    fun dayStart(ms: Long, z: ZoneId = ZoneId.systemDefault()) = start(Instant.ofEpochMilli(ms).atZone(z).toLocalDate(), z)
    fun dayEnd(ms: Long, z: ZoneId = ZoneId.systemDefault()) = endOf(Instant.ofEpochMilli(ms).atZone(z).toLocalDate(), z)
}
