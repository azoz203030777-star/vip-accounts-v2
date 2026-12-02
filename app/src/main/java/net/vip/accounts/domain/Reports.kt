package net.vip.accounts.domain

import java.time.Instant
import java.time.ZoneId

/** سطر حركة مسطّح للتقارير والبحث. كل التقارير تُحسب من هذه الأسطر فقط، وبأثر الحساب/الصندوق المخزّن. */
data class Row(
    val id: Long, val at: Long, val actualAt: Long?, val type: TxType,
    val accountId: Long?, val accountName: String?, val accountPhone: String?, val accountTypeName: String?,
    val cashBoxId: Long?, val currency: String, val amount: Long, val accountDelta: Long, val cashDelta: Long,
    val categoryId: Long?, val categoryName: String?, val counterparty: String?, val details: String?, val notes: String?,
    val isReversal: Boolean, val transferGroup: String?,
)

data class Filter(
    val from: Long? = null, val to: Long? = null, val accountId: Long? = null, val accountTypeName: String? = null,
    val types: Set<TxType> = emptySet(), val categoryId: Long? = null, val currency: String? = null,
    val minAmount: Long? = null, val maxAmount: Long? = null, val query: String = "", val cashBoxId: Long? = null,
)

enum class SortKey { DATE, AMOUNT, NAME, CATEGORY }

object Reports {
    fun signed(r: Row) = if (r.isReversal) -r.amount else r.amount
    private fun day(ms: Long, z: ZoneId) = Instant.ofEpochMilli(ms).atZone(z).toLocalDate()

    fun filter(rows: List<Row>, f: Filter, z: ZoneId = ZoneId.systemDefault()): List<Row> = rows.filter { r ->
        (f.from == null || r.at >= f.from) && (f.to == null || r.at <= f.to) &&
            (f.accountId == null || r.accountId == f.accountId) &&
            (f.accountTypeName == null || r.accountTypeName == f.accountTypeName) &&
            (f.types.isEmpty() || r.type in f.types) &&
            (f.categoryId == null || r.categoryId == f.categoryId) &&
            (f.currency == null || r.currency == f.currency) &&
            (f.cashBoxId == null || r.cashBoxId == f.cashBoxId) &&
            (f.minAmount == null || r.amount >= f.minAmount) && (f.maxAmount == null || r.amount <= f.maxAmount) &&
            (f.query.isBlank() || matches(r, f.query, z))
    }

    fun sort(rows: List<Row>, key: SortKey, ascending: Boolean = false): List<Row> {
        val c: Comparator<Row> = when (key) {
            SortKey.DATE -> compareBy<Row>({ it.at }, { it.id })
            SortKey.AMOUNT -> compareBy<Row>({ it.amount }, { it.id })
            SortKey.NAME -> compareBy<Row>({ it.accountName ?: "" }, { it.id })
            SortKey.CATEGORY -> compareBy<Row>({ it.categoryName ?: "" }, { it.id })
        }
        return rows.sortedWith(if (ascending) c else c.reversed())
    }

    /** بحث شامل: الاسم، الهاتف، التفاصيل، الملاحظات، التصنيف، الجهة، المبلغ، التاريخ. */
    fun matches(r: Row, query: String, z: ZoneId = ZoneId.systemDefault()): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        val digits = q.replace(",", "")
        val d = day(r.at, z)
        val dateText = "%02d-%02d-%04d".format(d.dayOfMonth, d.monthValue, d.year)
        return listOf(r.accountName, r.accountPhone, r.details, r.notes, r.categoryName, r.counterparty, TxLabels.label(r.type, r.isReversal))
            .any { it != null && it.lowercase().contains(q) } ||
            (digits.isNotEmpty() && digits.all { it.isDigit() || it == '-' } && r.amount.toString().contains(digits)) ||
            dateText.contains(q)
    }

    // ---------- ملخصات الفترات ----------
    data class Period(
        val currency: String, val income: Long, val expense: Long, val receipts: Long, val payments: Long,
        val netCash: Long, val count: Int,
        val salesCash: Long = 0, val salesCredit: Long = 0,
    ) { val netMovement get() = income - expense }

    fun periodSummary(rows: List<Row>): List<Period> = rows.groupBy { it.currency }.map { (cur, rs) ->
        fun sum(t: TxType) = rs.filter { it.type == t }.sumOf(::signed)
        Period(cur, sum(TxType.INCOME), sum(TxType.EXPENSE), sum(TxType.RECEIPT), sum(TxType.PAYMENT),
            rs.sumOf { it.cashDelta }, rs.size, sum(TxType.SALE_CASH), sum(TxType.SALE_CREDIT))
    }.sortedBy { it.currency }

    fun grouped(rows: List<Row>, key: (Row) -> String): List<Pair<String, List<Period>>> =
        rows.groupBy(key).toSortedMap().map { (k, rs) -> k to periodSummary(rs) }

    fun byDay(rows: List<Row>, z: ZoneId = ZoneId.systemDefault()) = grouped(rows) { day(it.at, z).toString() }
    fun byMonth(rows: List<Row>, z: ZoneId = ZoneId.systemDefault()) = grouped(rows) { day(it.at, z).let { d -> "%04d-%02d".format(d.year, d.monthValue) } }

    // ---------- التصنيفات والمصادر ----------
    data class CategoryTotal(val category: String, val currency: String, val total: Long, val count: Int)

    fun categoryTotals(rows: List<Row>, type: TxType): List<CategoryTotal> =
        rows.filter { it.type == type }.groupBy { (it.categoryName ?: "بدون تصنيف") to it.currency }
            .map { (k, rs) -> CategoryTotal(k.first, k.second, rs.sumOf(::signed), rs.size) }
            .sortedWith(compareBy<CategoryTotal>({ it.currency }).thenByDescending { it.total })

    fun counterpartyTotals(rows: List<Row>, type: TxType): List<CategoryTotal> =
        rows.filter { it.type == type }.groupBy { (it.counterparty?.takeIf { s -> s.isNotBlank() } ?: it.accountName ?: "غير محدد") to it.currency }
            .map { (k, rs) -> CategoryTotal(k.first, k.second, rs.sumOf(::signed), rs.size) }
            .sortedWith(compareBy<CategoryTotal>({ it.currency }).thenByDescending { it.total })

    // ---------- الحسابات والأرصدة ----------
    data class AccountBalance(val accountId: Long, val name: String, val typeName: String?, val phone: String?, val currency: String, val balance: Long, val lastAt: Long)

    fun accountBalances(rows: List<Row>): List<AccountBalance> =
        rows.filter { it.accountId != null }.groupBy { it.accountId!! to it.currency }.map { (k, rs) ->
            val f = rs.first()
            AccountBalance(k.first, f.accountName ?: "", f.accountTypeName, f.accountPhone, k.second, rs.sumOf { it.accountDelta }, rs.maxOf { it.at })
        }.sortedWith(compareBy<AccountBalance>({ it.currency }, { it.name }))

    data class TotalsReport(val currency: String, val owedToUs: Long, val weOwe: Long, val accounts: Int, val settled: Int, val entries: Int) { val net get() = owedToUs - weOwe }

    fun totalsReport(all: List<Row>): List<TotalsReport> {
        val bals = accountBalances(all)
        return bals.groupBy { it.currency }.map { (cur, bs) ->
            val t = LedgerRules.totals(bs.map { it.balance })
            TotalsReport(cur, t.owedToUs, t.weOwe, bs.size, bs.count { it.balance == 0L }, all.count { it.currency == cur })
        }.sortedBy { it.currency }
    }

    // ---------- كشف الحساب ----------
    data class StatementLine(val row: Row, val before: Long, val after: Long)
    data class StatementReport(
        val currency: String, val opening: Long, val lines: List<StatementLine>,
        val totalCredit: Long /* له: مجموع الزيادات */, val totalDebit: Long /* عليه: مجموع النقصان */, val closing: Long,
    )

    fun statement(accountRows: List<Row>, currency: String, from: Long?, to: Long?): StatementReport {
        val sorted = accountRows.filter { it.currency == currency }.sortedWith(compareBy({ it.at }, { it.id }))
        val opening = if (from == null) 0L else sorted.filter { it.at < from }.sumOf { it.accountDelta }
        val inRange = sorted.filter { (from == null || it.at >= from) && (to == null || it.at <= to) }
        var run = opening
        val lines = inRange.map { r -> val b = run; run += r.accountDelta; StatementLine(r, b, run) }
        return StatementReport(currency, opening, lines, inRange.filter { it.accountDelta > 0 }.sumOf { it.accountDelta },
            inRange.filter { it.accountDelta < 0 }.sumOf { -it.accountDelta }, run)
    }

    // ---------- الموزعون ----------
    data class DistributorLine(val accountId: Long, val name: String, val phone: String?, val currency: String,
                               val deliveries: Long, val receipts: Long, val payments: Long, val balance: Long, val entries: Int)

    /** deliveries = ما سُلِّم له (مبالغ عليه)، receipts = ما استلمناه منه، payments = ما دفعناه له. التدفقات داخل الفترة والرصيد كلي. */
    fun distributors(all: List<Row>, periodRows: List<Row>, typeNames: Set<String>): List<DistributorLine> {
        val ids = all.filter { it.accountTypeName in typeNames }.mapNotNull { it.accountId }.toSet()
        return ids.flatMap { id ->
            val a = all.filter { it.accountId == id }
            a.groupBy { it.currency }.map { (cur, rs) ->
                val p = periodRows.filter { it.accountId == id && it.currency == cur }
                DistributorLine(id, rs.first().accountName ?: "", rs.first().accountPhone, cur,
                    p.filter { it.type == TxType.OWED_BY_HIM }.sumOf(::signed), p.filter { it.type == TxType.RECEIPT }.sumOf(::signed),
                    p.filter { it.type == TxType.PAYMENT }.sumOf(::signed), rs.sumOf { it.accountDelta }, p.size)
            }
        }.sortedWith(compareBy<DistributorLine>({ it.currency }, { it.name }))
    }

    // ---------- حركة الصندوق ----------
    data class CashReport(val currency: String, val opening: Long, val inflow: Long, val outflow: Long,
                          val transfersIn: Long, val transfersOut: Long, val closing: Long)

    fun cashReport(all: List<Row>, currency: String, from: Long?, to: Long?, boxId: Long? = null): CashReport {
        val rs = all.filter { it.currency == currency && it.cashBoxId != null && (boxId == null || it.cashBoxId == boxId) && it.cashDelta != 0L }
        val opening = if (from == null) 0L else rs.filter { it.at < from }.sumOf { it.cashDelta }
        val p = rs.filter { (from == null || it.at >= from) && (to == null || it.at <= to) }
        val tr = p.filter { it.type == TxType.CASH_TRANSFER_IN || it.type == TxType.CASH_TRANSFER_OUT }
        val other = p - tr.toSet()
        return CashReport(currency, opening, other.filter { it.cashDelta > 0 }.sumOf { it.cashDelta }, other.filter { it.cashDelta < 0 }.sumOf { -it.cashDelta },
            tr.filter { it.cashDelta > 0 }.sumOf { it.cashDelta }, tr.filter { it.cashDelta < 0 }.sumOf { -it.cashDelta }, opening + p.sumOf { it.cashDelta })
    }
}
