package net.vip.accounts.domain

import java.time.Instant
import java.time.ZoneId

/** جدول تقرير عام يُعرض على الشاشة ويُصدَّر كما هو إلى PDF وCSV. */
data class ReportTable(
    val title: String, val subtitle: String, val headers: List<String>, val rows: List<List<String>>,
    val summary: List<Pair<String, String>>, val weights: List<Float>,
)

class Fmt(private val decimals: Map<String, Int>, private val symbols: Map<String, String>, val zone: ZoneId = ZoneId.systemDefault()) {
    fun money(minor: Long, cur: String) = MoneyFormat.format(minor, decimals[cur] ?: 0) + (symbols[cur]?.let { " $it" } ?: "")
    fun date(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().let { "%02d-%02d-%04d".format(it.dayOfMonth, it.monthValue, it.year) }
    fun balance(b: Long, cur: String) = TxLabels.balanceWords(b) { money(it, cur) }
}

enum class ReportKind(val ar: String) {
    TOTALS("إجمالي المبالغ"), SALES("المبيعات"), DETAILS("تفاصيل العمليات"), DAILY("التقرير اليومي"), MONTHLY("التقرير الشهري"),
    ACCOUNTS("تقرير الحسابات"), STATEMENT("سجل حساب العميل"), EXPENSES("المصروفات"), INCOMES("الإيرادات"),
    CATEGORIES("إجمالي التصنيفات"), CASH("حركة الصندوق"), DISTRIBUTORS("الموزعون"),
}

object ReportTables {
    val distributorTypes = setOf("موزع كروت", "وكيل")

    /** الرصيد بعد كل عملية لكل (حساب، عملة) محسوبًا على كل الحركات، فيتطابق مع كشف الحساب والرئيسية. */
    fun runningAfter(all: List<Row>): Map<Long, Long> {
        val out = HashMap<Long, Long>()
        all.filter { it.accountId != null }.groupBy { it.accountId to it.currency }.values.forEach { g ->
            var run = 0L
            g.sortedWith(compareBy({ it.at }, { it.id })).forEach { run += it.accountDelta; out[it.id] = run }
        }
        return out
    }

    private fun period(f: Filter, fmt: Fmt) = when {
        f.from == null && f.to == null -> "كل الفترات"
        else -> "من ${f.from?.let(fmt::date) ?: "البداية"} إلى ${f.to?.let(fmt::date) ?: "اليوم"}"
    }
    private fun sub(f: Filter, fmt: Fmt, extra: String? = null) =
        listOfNotNull(period(f, fmt), f.currency?.let { "العملة: $it" }, extra).joinToString(" · ")

    fun build(kind: ReportKind, all: List<Row>, f: Filter, fmt: Fmt, accountTitle: String? = null, boxName: ((Long) -> String)? = null): ReportTable {
        val rows = Reports.filter(all, f, fmt.zone)
        val title = kind.ar
        return when (kind) {
            ReportKind.TOTALS -> {
                val t = Reports.totalsReport(all.filter { f.currency == null || it.currency == f.currency })
                ReportTable(title, "الأرصدة الحالية", listOf("العملة", "لنا", "علينا", "الصافي", "الحسابات", "العمليات"),
                    t.map { listOf(it.currency, fmt.money(it.owedToUs, it.currency), fmt.money(it.weOwe, it.currency), fmt.money(it.net, it.currency), "${it.accounts}", "${it.entries}") },
                    emptyList(), listOf(1f, 2f, 2f, 2f, 1f, 1f))
            }
            ReportKind.SALES -> {
                val sales = rows.filter { it.type == TxType.SALE_CASH || it.type == TxType.SALE_CREDIT }
                val bal = all.filter { it.accountId != null }.groupBy { it.accountId to it.currency }.mapValues { (_, g) -> g.sumOf { it.accountDelta } }
                val groups = sales.groupBy { Triple(it.accountId, it.accountName ?: it.counterparty ?: "بدون اسم", it.currency) }
                val body = groups.entries.sortedBy { it.key.second }.map { (k, g) ->
                    val cash = g.filter { it.type == TxType.SALE_CASH }.sumOf(Reports::signed); val cr = g.filter { it.type == TxType.SALE_CREDIT }.sumOf(Reports::signed)
                    val coll = rows.filter { it.accountId != null && it.accountId == k.first && it.currency == k.third && it.type == TxType.RECEIPT }.sumOf(Reports::signed)
                    val rem = k.first?.let { maxOf(0L, -(bal[it to k.third] ?: 0L)) } ?: 0L
                    listOf(k.second, k.third, fmt.money(cash, k.third), fmt.money(cr, k.third), fmt.money(cash + cr, k.third), fmt.money(coll, k.third), fmt.money(rem, k.third))
                }
                val tot = Reports.periodSummary(sales)
                ReportTable(title, sub(f, fmt), listOf("العميل", "العملة", "مبيعات نقدية", "مبيعات آجلة", "إجمالي المبيعات", "استلمنا منه", "المتبقي عليه لنا"), body,
                    tot.map { "إجمالي المبيعات ${it.currency}" to "نقدي ${fmt.money(it.salesCash, it.currency)} · آجل ${fmt.money(it.salesCredit, it.currency)} · الكل ${fmt.money(it.salesCash + it.salesCredit, it.currency)}" },
                    listOf(1.8f, 0.8f, 1.5f, 1.5f, 1.6f, 1.5f, 1.6f))
            }
            ReportKind.DETAILS -> {
                val after = runningAfter(all)
                val list = Reports.sort(rows, SortKey.DATE, ascending = true)
                ReportTable(title, sub(f, fmt), listOf("التاريخ", "الحساب", "النوع", "المبلغ", "التصنيف", "التفاصيل", "الرصيد بعد"),
                    list.map { r -> listOf(fmt.date(r.at), r.accountName ?: "—", TxLabels.label(r.type, r.isReversal), fmt.money(r.amount, r.currency),
                        r.categoryName ?: "", listOfNotNull(r.details, r.actualAt?.let { "حدثت فعليًا " + fmt.date(it) }).joinToString(" · "),
                        if (r.accountId != null) fmt.balance(after[r.id] ?: 0, r.currency) else "") },
                    listOf("عدد العمليات" to "${list.size}"), listOf(1.3f, 1.6f, 1.4f, 1.6f, 1.2f, 2.2f, 1.8f))
            }
            ReportKind.DAILY, ReportKind.MONTHLY -> {
                val g = if (kind == ReportKind.DAILY) Reports.byDay(rows, fmt.zone) else Reports.byMonth(rows, fmt.zone)
                val body = g.flatMap { (k, ps) -> ps.map { p -> listOf(k, p.currency, fmt.money(p.income, p.currency), fmt.money(p.expense, p.currency),
                    fmt.money(p.receipts, p.currency), fmt.money(p.payments, p.currency), fmt.money(p.netMovement, p.currency), "${p.count}") } }
                val tot = Reports.periodSummary(rows)
                ReportTable(title, sub(f, fmt), listOf(if (kind == ReportKind.DAILY) "اليوم" else "الشهر", "العملة", "الإيرادات", "المصروفات", "استلمنا", "دفعنا", "صافي الحركة", "العمليات"),
                    body, tot.map { "الإجمالي ${it.currency}" to "إيراد ${fmt.money(it.income, it.currency)} · مصروف ${fmt.money(it.expense, it.currency)} · صافي ${fmt.money(it.netMovement, it.currency)}" },
                    listOf(1.4f, 0.8f, 1.5f, 1.5f, 1.5f, 1.5f, 1.6f, 0.8f))
            }
            ReportKind.ACCOUNTS -> {
                val bals = Reports.accountBalances(all).filter { b ->
                    (f.currency == null || b.currency == f.currency) && (f.accountTypeName == null || b.typeName == f.accountTypeName) &&
                        (f.minAmount == null || kotlin.math.abs(b.balance) >= f.minAmount) && (f.maxAmount == null || kotlin.math.abs(b.balance) <= f.maxAmount) &&
                        (f.query.isBlank() || b.name.contains(f.query, true) || (b.phone ?: "").contains(f.query))
                }
                ReportTable(title, "الأرصدة الحالية", listOf("الحساب", "النوع", "الهاتف", "العملة", "الرصيد", "آخر نشاط"),
                    bals.map { listOf(it.name, it.typeName ?: "", it.phone ?: "", it.currency, fmt.balance(it.balance, it.currency), fmt.date(it.lastAt)) },
                    Reports.totalsReport(all).filter { f.currency == null || it.currency == f.currency }
                        .map { "${it.currency}" to "لنا ${fmt.money(it.owedToUs, it.currency)} · علينا ${fmt.money(it.weOwe, it.currency)}" },
                    listOf(2f, 1.3f, 1.4f, 0.9f, 2f, 1.3f))
            }
            ReportKind.STATEMENT -> {
                val id = f.accountId
                if (id == null) return ReportTable(title, "اختر حسابًا لعرض كشفه", listOf("ملاحظة"), emptyList(), emptyList(), listOf(1f))
                val ar = all.filter { it.accountId == id }
                val curs = (if (f.currency != null) listOf(f.currency) else ar.map { it.currency }.distinct().sorted())
                val body = ArrayList<List<String>>(); val summ = ArrayList<Pair<String, String>>()
                for (c in curs) {
                    val st = Reports.statement(ar, c, f.from, f.to)
                    if (curs.size > 1 || st.opening != 0L) body += listOf("", "", "رصيد افتتاحي", "", "", fmt.balance(st.opening, c))
                    st.lines.forEach { l -> body += listOf(fmt.date(l.row.at), TxLabels.label(l.row.type, l.row.isReversal),
                        listOfNotNull(l.row.details, l.row.actualAt?.let { "حدثت فعليًا " + fmt.date(it) }).joinToString(" · "),
                        if (l.row.accountDelta > 0) fmt.money(l.row.accountDelta, c) else "", if (l.row.accountDelta < 0) fmt.money(-l.row.accountDelta, c) else "",
                        fmt.balance(l.after, c)) }
                    summ += "$c: إجمالي له" to fmt.money(st.totalCredit, c); summ += "$c: إجمالي عليه" to fmt.money(st.totalDebit, c)
                    summ += "$c: الرصيد النهائي" to fmt.balance(st.closing, c)
                }
                ReportTable("سجل حساب ${accountTitle ?: ""}".trim(), sub(f, fmt), listOf("التاريخ", "النوع", "التفاصيل", "نحن علينا له", "هو عليه لنا", "الرصيد"), body, summ, listOf(1.3f, 1.4f, 2.4f, 1.4f, 1.4f, 1.9f))
            }
            ReportKind.EXPENSES, ReportKind.INCOMES -> {
                val t = if (kind == ReportKind.EXPENSES) TxType.EXPENSE else TxType.INCOME
                val list = Reports.sort(rows.filter { it.type == t }, SortKey.DATE, true)
                ReportTable(title, sub(f, fmt), listOf("التاريخ", if (t == TxType.EXPENSE) "الجهة المستفيدة" else "المصدر", "التصنيف", "المبلغ", "التفاصيل"),
                    list.map { listOf(fmt.date(it.at), it.counterparty ?: it.accountName ?: "", it.categoryName ?: "", (if (it.isReversal) "-" else "") + fmt.money(it.amount, it.currency), it.details ?: "") },
                    Reports.periodSummary(list).map { "الإجمالي ${it.currency}" to fmt.money(if (t == TxType.EXPENSE) it.expense else it.income, it.currency) },
                    listOf(1.3f, 1.8f, 1.5f, 1.6f, 2.4f))
            }
            ReportKind.CATEGORIES -> {
                val e = Reports.categoryTotals(rows, TxType.EXPENSE).map { listOf("مصروف", it.category, it.currency, fmt.money(it.total, it.currency), "${it.count}") }
                val i = Reports.categoryTotals(rows, TxType.INCOME).map { listOf("إيراد", it.category, it.currency, fmt.money(it.total, it.currency), "${it.count}") }
                ReportTable(title, sub(f, fmt), listOf("النوع", "التصنيف", "العملة", "الإجمالي", "العمليات"), i + e, emptyList(), listOf(1f, 2f, 1f, 2f, 1f))
            }
            ReportKind.CASH -> {
                val curs = all.filter { it.cashDelta != 0L }.map { it.currency }.distinct().sorted().filter { f.currency == null || it == f.currency }
                ReportTable(title, sub(f, fmt, f.cashBoxId?.let { boxName?.invoke(it) }), listOf("العملة", "الرصيد الافتتاحي", "الإيداعات", "السحوبات", "تحويلات واردة", "تحويلات صادرة", "الرصيد النهائي"),
                    curs.map { c -> val r = Reports.cashReport(all, c, f.from, f.to, f.cashBoxId)
                        listOf(c, fmt.money(r.opening, c), fmt.money(r.inflow, c), fmt.money(r.outflow, c), fmt.money(r.transfersIn, c), fmt.money(r.transfersOut, c), fmt.money(r.closing, c)) },
                    emptyList(), listOf(0.8f, 1.6f, 1.5f, 1.5f, 1.5f, 1.5f, 1.7f))
            }
            ReportKind.DISTRIBUTORS -> {
                val d = Reports.distributors(all.filter { f.currency == null || it.currency == f.currency }, rows, distributorTypes)
                ReportTable(title, sub(f, fmt), listOf("الموزع", "الهاتف", "العملة", "التسليمات", "استلمنا", "دفعنا", "الرصيد"),
                    d.map { listOf(it.name, it.phone ?: "", it.currency, fmt.money(it.deliveries, it.currency), fmt.money(it.receipts, it.currency), fmt.money(it.payments, it.currency), fmt.balance(it.balance, it.currency)) },
                    emptyList(), listOf(1.8f, 1.3f, 0.8f, 1.5f, 1.5f, 1.5f, 1.9f))
            }
        }
    }
}
