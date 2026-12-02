package net.vip.accounts.domain

import java.math.BigDecimal
import java.math.RoundingMode

/** تنسيق وتحليل المبالغ. الأرقام اللاتينية مع فاصل الآلاف، كما في تطبيق المرجع. */
object MoneyFormat {
    fun format(minor: Long, decimals: Int): String {
        val neg = minor < 0
        val abs = if (neg) -minor else minor
        val bd = BigDecimal.valueOf(abs, decimals)
        val plain = bd.setScale(decimals, RoundingMode.UNNECESSARY).toPlainString()
        val parts = plain.split('.')
        val intPart = parts[0].reversed().chunked(3).joinToString(",").reversed()
        val s = if (decimals > 0) intPart + "." + parts[1] else intPart
        return if (neg) "-$s" else s
    }

    /** يحوّل نص المستخدم إلى أصغر وحدة. يقبل الأرقام العربية والفواصل. null إن كان غير صالح أو صفرًا/سالبًا. */
    fun parse(input: String, decimals: Int): Long? {
        val sb = StringBuilder()
        for (ch in input.trim()) when {
            ch in '0'..'9' -> sb.append(ch)
            ch in '٠'..'٩' -> sb.append(ch - '٠')
            ch in '۰'..'۹' -> sb.append(ch - '۰')
            ch == '.' || ch == '٫' -> sb.append('.')
            ch == ',' || ch == '٬' || ch == '،' || ch == ' ' -> {}
            else -> return null
        }
        val s = sb.toString()
        if (s.isEmpty() || s.count { it == '.' } > 1 || s.startsWith('.') && s.length == 1) return null
        val frac = s.substringAfter('.', "")
        if (frac.length > decimals) return null
        val bd = try { BigDecimal(s) } catch (e: NumberFormatException) { return null }
        if (bd.signum() <= 0) return null
        val minor = bd.movePointRight(decimals)
        return try { minor.longValueExact() } catch (e: ArithmeticException) { null }
    }
}

/** ملخص الرئيسية لعملة واحدة. بلا أي جمع بين العملات، وبلا تعريف جديد لـ«إجمالي الأموال». */
data class CurrencySummary(
    val currencyCode: String,
    val cash: Long,
    val owedToUs: Long,
    val weOwe: Long,
    val accountsOwingUs: Int,
    val accountsWeOwe: Int,
) {
    /** صافي الحسابات فقط: لنا − علينا. */
    val net get() = owedToUs - weOwe
    /** إجمالي الأموال (قرار المالك): الصندوق + لنا − علينا، لكل عملة على حدة. */
    val totalMoney get() = cash + owedToUs - weOwe
}

object HomeSummary {
    data class Bal(val accountId: Long, val currencyCode: String, val balance: Long)

    fun build(
        currencies: List<String>,
        accountBalances: List<Bal>,
        cashByCurrency: Map<String, Long>,
    ): List<CurrencySummary> = currencies.map { cur ->
        val bs = accountBalances.filter { it.currencyCode == cur }.map { it.balance }
        val t = LedgerRules.totals(bs)
        CurrencySummary(cur, cashByCurrency[cur] ?: 0, t.owedToUs, t.weOwe, bs.count { it < 0 }, bs.count { it > 0 })
    }.filter { it.cash != 0L || it.owedToUs != 0L || it.weOwe != 0L }
}
