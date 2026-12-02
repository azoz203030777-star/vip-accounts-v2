package net.vip.accounts.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LedgerRulesTest {

    private fun apply(balance: Long, type: TxType, amount: Long) =
        balance + LedgerRules.effect(type, amount).accountDelta

    @Test fun ahmadExampleFromSpec() {
        // 10,000 له ثم 3,000 عليه ثم استلام 2,000 منه => نحن مدينون له بـ 9,000
        var b = 0L
        b = apply(b, TxType.OWED_TO_HIM, 10_000)
        b = apply(b, TxType.OWED_BY_HIM, 3_000)
        b = apply(b, TxType.RECEIPT, 2_000)
        assertEquals(9_000, b)
        assertEquals(LedgerRules.Side.THEIRS, LedgerRules.sideOf(b))
    }

    @Test fun debtorPaysUs() {
        var b = apply(0, TxType.OWED_BY_HIM, 5_000)   // هو مدين لنا
        assertEquals(-5_000, b)
        b = apply(b, TxType.RECEIPT, 2_000)          // سدّد جزءًا
        assertEquals(-3_000, b)
    }

    @Test fun cashMovesOnlyOnRealMoney() {
        assertEquals(0, LedgerRules.effect(TxType.OWED_TO_HIM, 100).cashDelta)
        assertEquals(0, LedgerRules.effect(TxType.OWED_BY_HIM, 100).cashDelta)
        assertEquals(+100, LedgerRules.effect(TxType.RECEIPT, 100).cashDelta)
        assertEquals(-100, LedgerRules.effect(TxType.PAYMENT, 100).cashDelta)
        assertEquals(+100, LedgerRules.effect(TxType.INCOME, 100, hasAccount = false).cashDelta)
        assertEquals(-100, LedgerRules.effect(TxType.EXPENSE, 100, hasAccount = false).cashDelta)
    }

    @Test fun incomeExpenseAccountIsOptional() {
        assertEquals(0, LedgerRules.effect(TxType.EXPENSE, 100, hasAccount = false).accountDelta)
        assertEquals(-100, LedgerRules.effect(TxType.EXPENSE, 100, hasAccount = true).accountDelta)
        assertEquals(+100, LedgerRules.effect(TxType.INCOME, 100, hasAccount = true).accountDelta)
    }

    @Test fun settlementZeroesBalanceWithoutCash() {
        for (before in listOf(9_000L, -3_000L)) {
            val e = LedgerRules.effect(TxType.SETTLEMENT, LedgerRules.settlementAmount(before), balanceBefore = before)
            assertEquals(0, before + e.accountDelta)
            assertEquals(0, e.cashDelta)
        }
        assertThrows(LedgerException::class.java) {
            LedgerRules.effect(TxType.SETTLEMENT, 0, balanceBefore = 0)
        }
    }

    @Test fun transferIsNetZeroAndNeverIncomeOrExpense() {
        val out = LedgerRules.effect(TxType.TRANSFER_OUT, 700)
        val inn = LedgerRules.effect(TxType.TRANSFER_IN, 700)
        assertEquals(0, out.accountDelta + inn.accountDelta)
        assertEquals(false, TxType.TRANSFER_OUT.isIncome || TxType.TRANSFER_OUT.isExpense)
        val c1 = LedgerRules.effect(TxType.CASH_TRANSFER_OUT, 50)
        val c2 = LedgerRules.effect(TxType.CASH_TRANSFER_IN, 50)
        assertEquals(0, c1.cashDelta + c2.cashDelta)
    }

    @Test fun rejectsNonPositiveAmounts() {
        assertThrows(LedgerException::class.java) { LedgerRules.effect(TxType.RECEIPT, 0) }
        assertThrows(LedgerException::class.java) { LedgerRules.effect(TxType.PAYMENT, -5) }
    }

    @Test fun totalsNeverMixSignsWrong() {
        val t = LedgerRules.totals(listOf(8_000, 1_000, -200, -16_300))
        assertEquals(9_000, t.weOwe)
        assertEquals(16_500, t.owedToUs)
        assertEquals(7_500, t.net)
    }

    @Test fun runningBalanceMatchesFinalBalance() {
        val inputs = listOf(
            Statement.Input(3, 30, TxType.RECEIPT, 2_000, +2_000),
            Statement.Input(1, 10, TxType.OWED_TO_HIM, 10_000, +10_000),
            Statement.Input(2, 20, TxType.OWED_BY_HIM, 3_000, -3_000),
        )
        val lines = Statement.build(inputs)
        assertEquals(listOf(10_000L, 7_000L, 9_000L), lines.map { it.balanceAfter })
        assertEquals(inputs.sumOf { it.accountDelta }, lines.last().balanceAfter)
    }

    @Test fun openingBalanceSigns() {
        assertEquals(+500, LedgerRules.effect(TxType.OPENING_ACCOUNT, 500, openingSign = 1).accountDelta)
        assertEquals(-500, LedgerRules.effect(TxType.OPENING_ACCOUNT, 500, openingSign = -1).accountDelta)
        assertEquals(+500, LedgerRules.effect(TxType.OPENING_CASH, 500).cashDelta)
    }
}

class CorrectionsAndFormatTest {
    private val p = Corrections::Pos
    @Test fun reversalCancelsOriginalExactly() {
        for (t in TxType.entries.filter { it != TxType.SETTLEMENT && !it.name.startsWith("OPENING") }) {
            val e = LedgerRules.effect(t, 1234)
            val r = Corrections.reverse(e)
            assertEquals(0, e.accountDelta + r.accountDelta)
            assertEquals(0, e.cashDelta + r.cashDelta)
        }
    }
    @Test fun lockedWhenSettlementAfter() {
        val entry = p(100, 5)
        assertEquals(Corrections.Lock.SETTLED_AFTER,
            Corrections.lockOf(TxType.RECEIPT, false, false, entry, listOf(p(200, 9))))
        assertEquals(Corrections.Lock.OPEN,
            Corrections.lockOf(TxType.RECEIPT, false, false, entry, listOf(p(50, 1))))
        // نفس الوقت: الأعلى معرّفًا يعتبر لاحقًا
        assertEquals(Corrections.Lock.SETTLED_AFTER,
            Corrections.lockOf(TxType.RECEIPT, false, false, p(100, 5), listOf(p(100, 6))))
        assertEquals(Corrections.Lock.OPEN,
            Corrections.lockOf(TxType.RECEIPT, false, false, p(100, 7), listOf(p(100, 6))))
    }
    @Test fun immutableKinds() {
        val none = emptyList<Corrections.Pos>()
        assertEquals(Corrections.Lock.IS_SETTLEMENT, Corrections.lockOf(TxType.SETTLEMENT, false, false, p(1, 1), none))
        assertEquals(Corrections.Lock.IS_REVERSAL, Corrections.lockOf(TxType.RECEIPT, true, false, p(1, 1), none))
        assertEquals(Corrections.Lock.ALREADY_REVERSED, Corrections.lockOf(TxType.RECEIPT, false, true, p(1, 1), none))
        assertEquals(false, Corrections.canReverse(Corrections.Lock.ALREADY_REVERSED))
        assertEquals(true, Corrections.canReverse(Corrections.Lock.SETTLED_AFTER))
        assertEquals(false, Corrections.canEditInPlace(Corrections.Lock.SETTLED_AFTER))
    }
    @Test fun backdatingBeforeSettlementBlocked() {
        assertEquals(false, Corrections.canPostAt(99, 100))
        assertEquals(true, Corrections.canPostAt(100, 100))
        assertEquals(true, Corrections.canPostAt(1, null))
    }
    @Test fun correctionScenarioEndsCorrect() {
        // له 10,000 (خطأ، المقصود 1,000) ثم تسوية ثم تصحيح
        var b = 10_000L
        val settleDelta = -b; b += settleDelta                  // تسوية => 0
        val orig = LedgerRules.effect(TxType.OWED_TO_HIM, 10_000)
        b += Corrections.reverse(orig).accountDelta             // عكس => -10,000
        b += LedgerRules.effect(TxType.OWED_TO_HIM, 1_000).accountDelta // الصحيح => -9,000
        // الرصيد بعد التسوية كان 0، والأثر الصافي للتصحيح = -9,000 (الفرق الحقيقي بين 10,000 و1,000)
        assertEquals(-9_000, b)
    }
    @Test fun formatAndParse() {
        assertEquals("1,234,567", MoneyFormat.format(1_234_567, 0))
        assertEquals("-2,000", MoneyFormat.format(-2_000, 0))
        assertEquals("12.50", MoneyFormat.format(1_250, 2))
        assertEquals("0.05", MoneyFormat.format(5, 2))
        assertEquals(10_000L, MoneyFormat.parse("10,000", 0))
        assertEquals(10_000L, MoneyFormat.parse("١٠٬٠٠٠", 0))
        assertEquals(1_250L, MoneyFormat.parse("12.5", 2))
        assertEquals(null, MoneyFormat.parse("12.5", 0))
        assertEquals(null, MoneyFormat.parse("0", 0))
        assertEquals(null, MoneyFormat.parse("-5", 0))
        assertEquals(null, MoneyFormat.parse("abc", 0))
        assertEquals(null, MoneyFormat.parse("1.2.3", 2))
        assertEquals(null, MoneyFormat.parse("", 0))
    }
    @Test fun homeSummaryPerCurrencyNeverMixes() {
        val s = HomeSummary.build(
            listOf("YER", "USD", "SAR"),
            listOf(HomeSummary.Bal(1, "YER", 8_000), HomeSummary.Bal(2, "YER", -16_300), HomeSummary.Bal(1, "USD", -50)),
            mapOf("YER" to 5_000L),
        )
        assertEquals(2, s.size) // SAR فارغة تُخفى
        val y = s.first { it.currencyCode == "YER" }
        assertEquals(16_300, y.owedToUs); assertEquals(8_000, y.weOwe); assertEquals(5_000, y.cash)
        assertEquals(1, y.accountsOwingUs); assertEquals(1, y.accountsWeOwe)
        assertEquals(50, s.first { it.currencyCode == "USD" }.owedToUs)
    }
}

class PresentationTest {
    private val rows = listOf(
        AccountRow(1, "أحمد", "777", 1, false, mapOf("YER" to 9_000L), 50),
        AccountRow(2, "سعيد", "733", 2, false, mapOf("YER" to -16_300L, "USD" to 5L), 70),
        AccountRow(3, "علي", null, 3, false, emptyMap(), null),
        AccountRow(4, "قديم", null, 4, true, mapOf("YER" to 1L), 10),
    )
    private fun ids(s: AccountSort, q: String = "", hide: Boolean = false, arch: Boolean = false) =
        AccountListLogic.apply(rows, q, s, "YER", hide, arch).map { it.id }

    @Test fun sorting() {
        assertEquals(listOf(1L, 2L, 3L), ids(AccountSort.NAME).sorted())
        assertEquals(listOf(1L, 3L, 2L), ids(AccountSort.MOST_WE_OWE))     // أحمد 9000 ثم الصفري ثم سعيد -16300
        assertEquals(listOf(2L, 3L, 1L), ids(AccountSort.MOST_OWED_TO_US))
        assertEquals(listOf(2L, 1L, 3L), ids(AccountSort.LAST_ACTIVITY))
        assertEquals(listOf(3L, 2L, 1L), ids(AccountSort.NEWEST))
    }
    @Test fun filters() {
        assertEquals(listOf(2L), ids(AccountSort.NAME, q = "سعي"))
        assertEquals(listOf(1L), ids(AccountSort.NAME, q = "777"))
        assertEquals(listOf(1L), ids(AccountSort.NAME, q = "9,000"))
        assertEquals(listOf(1L, 2L), ids(AccountSort.NAME, hide = true))
        assertEquals(4, ids(AccountSort.NAME, arch = true).size)
    }
    @Test fun labelsAndWords() {
        assertEquals("عكس: استلمنا منه", TxLabels.label(TxType.RECEIPT, true))
        assertEquals("نحن علينا له 9,000", TxLabels.balanceWords(9_000) { MoneyFormat.format(it, 0) })
        assertEquals("هو عليه لنا 3,000", TxLabels.balanceWords(-3_000) { MoneyFormat.format(it, 0) })
        assertEquals("مسوّى (صفر)", TxLabels.balanceWords(0) { "" })
    }
}

/**
 * محاكاة نقية تكرّر تسلسل المستودع باستعمال نفس دوال القواعد (planDate, lockOf, reverse, effect).
 * تختبر تركيب القواعد وليس كود Room نفسه.
 */
class SettlementScenarioTest {
    data class E(val id: Long, val at: Long, val actual: Long?, val type: TxType, val amt: Long, val delta: Long,
                 val reversalOf: Long? = null, val group: String? = null, val notes: String? = null)

    class Book {
        val es = ArrayList<E>(); private var next = 1L
        fun balance() = es.sumOf { it.delta }
        private fun latestSettlement() = es.filter { it.type == TxType.SETTLEMENT }.maxOfOrNull { it.at }
        fun post(type: TxType, amt: Long, requestedAt: Long, now: Long, confirm: Boolean = false, group: String? = null, actual: Long? = null): E {
            val eff = LedgerRules.effect(type, amt)
            return when (val p = Corrections.planDate(requestedAt, latestSettlement(), now)) {
                is Corrections.DatePlan.Direct -> E(next++, p.at, actual, type, amt, eff.accountDelta, group = group)
                is Corrections.DatePlan.Adjusted -> {
                    if (!confirm) throw BackdatedException(requestedAt, p.settlementAt)
                    E(next++, p.effectiveAt, p.actualAt, type, amt, eff.accountDelta, group = group,
                        notes = Corrections.adjustedNote(null, "D${p.actualAt}"))
                }
            }.also { es += it }
        }
        fun settle(at: Long): E {
            val before = balance()
            val eff = LedgerRules.effect(TxType.SETTLEMENT, LedgerRules.settlementAmount(before), balanceBefore = before)
            return E(next++, at, null, TxType.SETTLEMENT, kotlin.math.abs(before), eff.accountDelta).also { es += it }
        }
        fun lock(e: E): Corrections.Lock = Corrections.lockOf(
            e.type, e.reversalOf != null, es.any { it.reversalOf == e.id }, Corrections.Pos(e.at, e.id),
            es.filter { it.type == TxType.SETTLEMENT }.map { Corrections.Pos(it.at, it.id) })
        fun reverse(e: E, now: Long, group: String): E {
            if (!Corrections.canReverse(lock(e))) throw LedgerException("لا يمكن العكس")
            return E(next++, now, e.actual, e.type, e.amt, -e.delta, reversalOf = e.id, group = group).also { es += it }
        }
        fun correct(e: E, newType: TxType, newAmt: Long, now: Long): E {
            val g = "g$now"; reverse(e, now, g)
            return post(newType, newAmt, now, now, group = g, actual = if (e.at < now) e.at else null)
        }
    }

    @Test fun backdatedBeforeSettlementIsNeverSilent() {
        val b = Book()
        b.post(TxType.OWED_TO_HIM, 10_000, requestedAt = 100, now = 100)
        b.settle(at = 200)
        assertEquals(0, b.balance())
        // محاولة بتاريخ 150 (قبل التسوية) بلا موافقة => استثناء، ولا يتغير شيء
        val ex = assertThrows(BackdatedException::class.java) { b.post(TxType.OWED_BY_HIM, 500, 150, now = 300) }
        assertEquals(200, ex.settlementAt); assertEquals(150, ex.requestedAt)
        assertEquals(2, b.es.size); assertEquals(0, b.balance())
        // بعد الموافقة: يُسجَّل بتاريخ اليوم 300 مع التاريخ الفعلي 150 في الحقل والملاحظات
        val e = b.post(TxType.OWED_BY_HIM, 500, 150, now = 300, confirm = true)
        assertEquals(300, e.at); assertEquals(150L, e.actual)
        assertEquals(true, e.notes!!.contains("D150"))
        assertEquals(-500, b.balance())
        // التسوية السابقة لم تُمسّ
        assertEquals(200, b.es.first { it.type == TxType.SETTLEMENT }.at)
    }

    @Test fun entryAfterSettlementIsDirect() {
        val b = Book(); b.post(TxType.OWED_TO_HIM, 1_000, 100, 100); b.settle(200)
        val e = b.post(TxType.OWED_TO_HIM, 50, 250, now = 250)
        assertEquals(250, e.at); assertEquals(null, e.actual)
    }

    @Test fun correctionAfterSettlementKeepsOriginalAndDates() {
        val b = Book()
        val wrong = b.post(TxType.OWED_TO_HIM, 10_000, 100, 100)   // خطأ: المقصود 1,000
        b.settle(200)
        assertEquals(Corrections.Lock.SETTLED_AFTER, b.lock(wrong))
        val corrected = b.correct(wrong, TxType.OWED_TO_HIM, 1_000, now = 400)
        // الأصل باقٍ بتاريخه
        assertEquals(100, b.es.first { it.id == wrong.id }.at)
        assertEquals(10_000, b.es.first { it.id == wrong.id }.delta)
        // العكس بتاريخ التصحيح
        val rev = b.es.first { it.reversalOf == wrong.id }
        assertEquals(400, rev.at); assertEquals(-10_000, rev.delta)
        // الصحيح بتاريخ التصحيح مع تاريخ حدوث الأصل
        assertEquals(400, corrected.at); assertEquals(100L, corrected.actual); assertEquals(rev.group, corrected.group)
        // الرصيد النهائي: 0 (بعد التسوية) − 10,000 + 1,000 = −9,000 كما في الاختبار السابق
        assertEquals(-9_000, b.balance())
        // لا يمكن عكس الأصل مرتين ولا عكس القيد العكسي
        assertThrows(LedgerException::class.java) { b.reverse(wrong, 500, "x") }
        assertThrows(LedgerException::class.java) { b.reverse(rev, 500, "x") }
        // قيد التسوية لا يُعدَّل لكنه يُعكس
        assertEquals(Corrections.Lock.IS_SETTLEMENT, b.lock(b.es.first { it.type == TxType.SETTLEMENT }))
    }

    @Test fun totalMoneyFormula() {
        val s = HomeSummary.build(listOf("YER"), listOf(HomeSummary.Bal(1, "YER", -16_300), HomeSummary.Bal(2, "YER", 8_000)), mapOf("YER" to 5_000L))[0]
        assertEquals(5_000 + 16_300 - 8_000, s.totalMoney)
        assertEquals(13_300, s.totalMoney)
        val neg = HomeSummary.build(listOf("USD"), listOf(HomeSummary.Bal(1, "USD", 900)), mapOf("USD" to 100L))[0]
        assertEquals(-800, neg.totalMoney)
    }

    @Test fun adjustedNoteFormat() {
        assertEquals("قيد تصحيحي: تاريخ الحدوث الفعلي 01-01-2026 (قبل تصفية الحساب)", Corrections.adjustedNote(null, "01-01-2026"))
        assertEquals(true, Corrections.adjustedNote("ملاحظة", "x").startsWith("ملاحظة\n"))
    }
}

class ReportsTest {
    private val z = java.time.ZoneOffset.UTC
    private fun ms(y: Int, m: Int, d: Int) = java.time.LocalDate.of(y, m, d).atStartOfDay(z).toInstant().toEpochMilli() + 3_600_000
    private var n = 0L
    private fun row(at: Long, type: TxType, amt: Long, acc: Long? = null, name: String? = null, cur: String = "YER", cat: String? = null,
                    rev: Boolean = false, box: Long? = 1, typeName: String? = null, details: String? = null, cpty: String? = null): Row {
        val sign = if (rev) -1 else 1
        val e = LedgerRules.effect(type, amt, hasAccount = acc != null)
        return Row(++n, at, null, type, acc, name, null, typeName, if (e.cashDelta != 0L) box else null, cur, amt,
            sign * e.accountDelta, sign * e.cashDelta, null, cat, cpty, details, null, rev, null)
    }

    @Test fun periodSummaryNetsReversalsAndIgnoresTransfers() {
        val rows = listOf(
            row(ms(2026, 1, 1), TxType.INCOME, 1_000), row(ms(2026, 1, 1), TxType.INCOME, 500),
            row(ms(2026, 1, 1), TxType.INCOME, 500, rev = true),               // عكس
            row(ms(2026, 1, 1), TxType.EXPENSE, 300),
            row(ms(2026, 1, 1), TxType.TRANSFER_OUT, 9_000, acc = 1), row(ms(2026, 1, 1), TxType.TRANSFER_IN, 9_000, acc = 2),
            row(ms(2026, 1, 1), TxType.CASH_TRANSFER_OUT, 70), row(ms(2026, 1, 1), TxType.CASH_TRANSFER_IN, 70),
        )
        val p = Reports.periodSummary(rows).single()
        assertEquals(1_000, p.income); assertEquals(300, p.expense); assertEquals(700, p.netMovement)
        assertEquals(1_000 - 300, p.netCash)    // النقد: +1000 +500 −500 −300 ، والتحويلات صفر
    }

    @Test fun dailyAndMonthlyGrouping() {
        val rows = listOf(row(ms(2026, 1, 31), TxType.INCOME, 10), row(ms(2026, 2, 1), TxType.INCOME, 20), row(ms(2026, 2, 15), TxType.EXPENSE, 5))
        assertEquals(listOf("2026-01", "2026-02"), Reports.byMonth(rows, z).map { it.first })
        assertEquals(20, Reports.byMonth(rows, z)[1].second.single().income)
        assertEquals(3, Reports.byDay(rows, z).size)
    }

    @Test fun filtersCombine() {
        val rows = listOf(
            row(ms(2026, 3, 1), TxType.RECEIPT, 100, 1, "أحمد"), row(ms(2026, 3, 5), TxType.PAYMENT, 700, 1, "أحمد"),
            row(ms(2026, 3, 6), TxType.RECEIPT, 100, 2, "سعيد", cur = "USD"),
        )
        assertEquals(1, Reports.filter(rows, Filter(accountId = 1, minAmount = 500), z).size)
        assertEquals(1, Reports.filter(rows, Filter(currency = "USD"), z).size)
        assertEquals(2, Reports.filter(rows, Filter(from = ms(2026, 3, 1), to = ms(2026, 3, 5), types = setOf(TxType.RECEIPT, TxType.PAYMENT)), z).size)
        assertEquals(1, Reports.filter(rows, Filter(query = "سعي"), z).size)
        assertEquals(1, Reports.filter(rows, Filter(query = "700"), z).size)
        assertEquals(1, Reports.filter(rows, Filter(query = "05-03-2026"), z).size)
        assertEquals(listOf(700L, 100L, 100L), Reports.sort(rows, SortKey.AMOUNT).map { it.amount })
    }

    @Test fun statementOpeningClosingMatchBalance() {
        val rows = listOf(
            row(ms(2026, 1, 1), TxType.OWED_TO_HIM, 10_000, 1, "أحمد"), row(ms(2026, 2, 1), TxType.OWED_BY_HIM, 3_000, 1, "أحمد"),
            row(ms(2026, 3, 1), TxType.RECEIPT, 2_000, 1, "أحمد"),
        )
        val all = Reports.statement(rows, "YER", null, null)
        assertEquals(0, all.opening); assertEquals(9_000, all.closing)
        assertEquals(12_000, all.totalCredit); assertEquals(3_000, all.totalDebit)
        val feb = Reports.statement(rows, "YER", ms(2026, 2, 1) - 3_600_000, ms(2026, 2, 28))
        assertEquals(10_000, feb.opening); assertEquals(7_000, feb.closing); assertEquals(1, feb.lines.size)
        assertEquals(Reports.accountBalances(rows).single().balance, all.closing)
    }

    @Test fun totalsReportAndCategories() {
        val rows = listOf(
            row(1, TxType.OWED_BY_HIM, 16_300, 1, "أ"), row(2, TxType.OWED_TO_HIM, 8_000, 2, "ب"), row(3, TxType.OWED_TO_HIM, 5, 3, "ج", cur = "USD"),
            row(4, TxType.EXPENSE, 100, cat = "كهرباء"), row(5, TxType.EXPENSE, 50, cat = "كهرباء"), row(6, TxType.EXPENSE, 20, cat = "نقل"),
            row(7, TxType.EXPENSE, 50, cat = "كهرباء", rev = true),
        )
        val t = Reports.totalsReport(rows)
        assertEquals(16_300, t.first { it.currency == "YER" }.owedToUs); assertEquals(8_000, t.first { it.currency == "YER" }.weOwe)
        assertEquals(5, t.first { it.currency == "USD" }.weOwe)
        val c = Reports.categoryTotals(rows, TxType.EXPENSE)
        assertEquals(100, c.first { it.category == "كهرباء" }.total)   // 100 + 50 − 50
    }

    @Test fun distributorsAndCash() {
        val rows = listOf(
            row(10, TxType.OWED_BY_HIM, 5_000, 1, "موزع1", typeName = "موزع كروت"), row(20, TxType.RECEIPT, 2_000, 1, "موزع1", typeName = "موزع كروت"),
            row(30, TxType.OWED_BY_HIM, 1, 2, "مشترك", typeName = "مشترك"),
        )
        val d = Reports.distributors(rows, rows, setOf("موزع كروت")).single()
        assertEquals(5_000, d.deliveries); assertEquals(2_000, d.receipts); assertEquals(-3_000, d.balance)
        val cr = Reports.cashReport(rows, "YER", null, null)
        assertEquals(2_000, cr.inflow); assertEquals(2_000, cr.closing)
    }
}

class SecurityAndRecurrenceTest {
    @Test fun pinHashing() {
        val salt = PinHash.newSalt(); val h = PinHash.hash("1234", salt)
        assertEquals(true, PinHash.verify("1234", salt, h)); assertEquals(false, PinHash.verify("1235", salt, h))
        assertEquals(true, PinHash.valid("1234")); assertEquals(false, PinHash.valid("12")); assertEquals(false, PinHash.valid("12ab"))
        assertEquals(0L, PinHash.lockoutMillis(2)); assertEquals(true, PinHash.lockoutMillis(6) > 0)
    }

    @Test fun backupRoundTripPlainAndEncrypted() {
        val db = ByteArray(5000) { (it * 7).toByte() }
        val meta = BackupCrypto.Meta(1234L, "0.2.0", 1, 7, 99)
        val zip = BackupCrypto.pack(db, meta)
        for (pw in listOf(null, "كلمة-سر")) {
            val sealed = BackupCrypto.seal(zip, pw)
            assertEquals(pw != null, BackupCrypto.isEncrypted(sealed))
            val (m, d) = BackupCrypto.unpack(BackupCrypto.open(sealed, pw))
            assertEquals(meta, m); assertEquals(true, d.contentEquals(db))
        }
    }

    @Test fun backupRejectsBadInputs() {
        val sealed = BackupCrypto.seal(BackupCrypto.pack(ByteArray(10), BackupCrypto.Meta(1, "x", 1, 0, 0)), "abc")
        assertThrows(BackupException::class.java) { BackupCrypto.open(sealed, "wrong") }
        assertThrows(BackupException::class.java) { BackupCrypto.open(sealed, null) }
        val tampered = sealed.copyOf().also { it[it.size - 3] = (it[it.size - 3] + 1).toByte() }
        assertThrows(BackupException::class.java) { BackupCrypto.open(tampered, "abc") }
        assertThrows(BackupException::class.java) { BackupCrypto.open("random".toByteArray(), null) }
        assertThrows(BackupException::class.java) { BackupCrypto.unpack("not a zip".toByteArray()) }
    }

    @Test fun recurrenceIsDeterministicAndClamped() {
        val s = java.time.LocalDate.of(2026, 1, 31)
        val d = Recurrence.dueDates(s, null, Freq.MONTHLY, java.time.LocalDate.of(2026, 4, 30))
        assertEquals(listOf("2026-01-31", "2026-02-28", "2026-03-31", "2026-04-30"), d.map { it.toString() })
        assertEquals(d, Recurrence.dueDates(s, null, Freq.MONTHLY, java.time.LocalDate.of(2026, 4, 30)))
        assertEquals(2, Recurrence.dueDates(s, java.time.LocalDate.of(2026, 3, 1), Freq.MONTHLY, java.time.LocalDate.of(2027, 1, 1)).size)
        assertEquals(0, Recurrence.dueDates(java.time.LocalDate.of(2027, 1, 1), null, Freq.DAILY, java.time.LocalDate.of(2026, 1, 1)).size)
        assertEquals(8, Recurrence.dueDates(s, null, Freq.WEEKLY, s.plusDays(49)).size)
    }

    @Test fun csvQuoting() {
        val c = Csv.build(listOf("a", "b"), listOf(listOf("x,y", "he said \"hi\""), listOf("ok", "سطر")))
        assertEquals("﻿a,b\r\n\"x,y\",\"he said \"\"hi\"\"\"\r\nok,سطر\r\n", c)
    }

    @Test fun cashDepositWithdraw() {
        assertEquals(100, LedgerRules.effect(TxType.CASH_DEPOSIT, 100).cashDelta)
        assertEquals(-100, LedgerRules.effect(TxType.CASH_WITHDRAW, 100).cashDelta)
        assertEquals(0, LedgerRules.effect(TxType.CASH_DEPOSIT, 100).accountDelta)
    }
}

class ReportTablesTest {
    private val z = java.time.ZoneOffset.UTC
    private val fmt = Fmt(mapOf("YER" to 0), mapOf("YER" to "ر.ي"), z)
    private var n = 0L
    private fun row(at: Long, t: TxType, amt: Long, acc: Long?, name: String?, typeName: String? = null): Row {
        val e = LedgerRules.effect(t, amt, hasAccount = acc != null)
        return Row(++n, at, null, t, acc, name, null, typeName, if (e.cashDelta != 0L) 1 else null, "YER", amt, e.accountDelta, e.cashDelta, null, null, null, null, null, false, null)
    }
    private val rows = listOf(
        row(1_000, TxType.OWED_TO_HIM, 10_000, 1, "أحمد", "موزع كروت"), row(2_000, TxType.OWED_BY_HIM, 3_000, 1, "أحمد", "موزع كروت"),
        row(3_000, TxType.RECEIPT, 2_000, 1, "أحمد", "موزع كروت"), row(4_000, TxType.EXPENSE, 400, null, null),
    )

    @Test fun detailsRunningBalanceMatchesStatementAndAccounts() {
        val d = ReportTables.build(ReportKind.DETAILS, rows, Filter(), fmt)
        assertEquals("نحن علينا له 9,000 ر.ي", d.rows[2].last())
        val st = ReportTables.build(ReportKind.STATEMENT, rows, Filter(accountId = 1), fmt, "أحمد")
        assertEquals("نحن علينا له 9,000 ر.ي", st.rows.last().last())
        assertEquals(true, st.summary.any { it.first.endsWith("الرصيد النهائي") && it.second == "نحن علينا له 9,000 ر.ي" })
        val a = ReportTables.build(ReportKind.ACCOUNTS, rows, Filter(), fmt)
        assertEquals("نحن علينا له 9,000 ر.ي", a.rows.single()[4])
        val h = Reports.totalsReport(rows).single(); assertEquals(0, h.owedToUs); assertEquals(9_000, h.weOwe)
    }
    @Test fun statementNeedsAccount() { assertEquals(0, ReportTables.build(ReportKind.STATEMENT, rows, Filter(), fmt).rows.size) }
    @Test fun distributorsAndCashTables() {
        assertEquals(1, ReportTables.build(ReportKind.DISTRIBUTORS, rows, Filter(), fmt).rows.size)
        val c = ReportTables.build(ReportKind.CASH, rows, Filter(), fmt)
        assertEquals("1,600 ر.ي", c.rows.single().last())   // +2000 −400
        assertEquals(7, c.headers.size); assertEquals(c.headers.size, c.weights.size)
    }
    @Test fun everyReportKindBuildsWithMatchingColumns() {
        ReportKind.entries.forEach { k ->
            val t = ReportTables.build(k, rows, Filter(accountId = 1), fmt, "أحمد")
            assertEquals(t.headers.size, t.weights.size)
            t.rows.forEach { r -> assertEquals("$k", t.headers.size, r.size) }
        }
    }
}

class PeriodsTest {
    private val z = java.time.ZoneOffset.UTC
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = java.time.LocalDateTime.of(y, m, d, h, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
    @Test fun ranges() {
        val now = at(2026, 12, 1)           // الثلاثاء
        val (ds, de) = Periods.range(Preset.TODAY, now, z)
        assertEquals(at(2026, 12, 1, 0), ds!!); assertEquals(at(2026, 12, 2, 0) - 1, de!!)
        val (ws, _) = Periods.range(Preset.WEEK, now, z)
        assertEquals(at(2026, 11, 28, 0), ws!!)                    // السبت
        val (ms, me) = Periods.range(Preset.MONTH, now, z)
        assertEquals(at(2026, 12, 1, 0), ms!!); assertEquals(at(2027, 1, 1, 0) - 1, me!!)
        val (ys, ye) = Periods.range(Preset.YEAR, now, z)
        assertEquals(at(2026, 1, 1, 0), ys!!); assertEquals(at(2027, 1, 1, 0) - 1, ye!!)
        assertEquals(null to null, Periods.range(Preset.ALL, now, z))
    }
}

class BusinessScenarioTest {
    private var n = 0L
    private val YER = "YER"
    private fun row(at: Long, t: TxType, amt: Long, acc: Long?, name: String?, typeName: String?, reversal: Boolean = false): Row {
        var e = LedgerRules.effect(t, amt, hasAccount = acc != null)
        if (reversal) e = Corrections.reverse(e)
        return Row(++n, at, null, t, acc, name, null, typeName, if (e.cashDelta != 0L || t == TxType.SALE_CASH) 1 else null, YER, amt,
            e.accountDelta, e.cashDelta, null, null, null, null, null, reversal, null)
    }
    private val credit = "عميل آجل"; private val old = Words.OLD_DEBT_TYPE
    private val rows = listOf(
        row(1, TxType.SALE_CREDIT, 100_000, 1, "أحمد", credit),
        row(2, TxType.RECEIPT, 60_000, 1, "أحمد", credit),
        row(3, TxType.SALE_CASH, 30_000, 2, "محل النور", "عميل نقدي"),
        row(4, TxType.EXPENSE, 10_000, null, null, null),
        row(5, TxType.OPENING_ACCOUNT, 500_000, 3, "دين قديم", old),
        row(6, TxType.PAYMENT, 50_000, 3, "دين قديم", old),
    )
    private fun dash(r: List<Row>, p: List<Row> = r) = Dashboard.build(r, p, listOf(YER)).single()

    @Test fun ahmadExampleFromOwner() {
        val a = rows.filter { it.accountId == 1L }.map { it.type to it.accountDelta }
        assertEquals(CustomerSummary(100_000, 60_000, 40_000), CustomerSummary.of(a))
    }
    @Test fun dashboardNumbers() {
        val d = dash(rows)
        assertEquals(130_000, d.salesTotal); assertEquals(30_000, d.salesCash); assertEquals(100_000, d.salesCredit)
        assertEquals(60_000, d.collected)            // التحصيل ليس مبيعات
        assertEquals(40_000, d.remainingOnCustomers)
        assertEquals(10_000, d.expenses)             // سداد الدين القديم ليس مصروفًا
        assertEquals(450_000, d.oldDebtRemaining); assertEquals(50_000, d.oldDebtPaid); assertEquals(500_000, d.oldDebtTotal)
        assertEquals(30_000, d.cash)                 // 60,000 + 30,000 − 10,000 − 50,000
    }
    @Test fun cashSaleDoesNotChangeCustomerBalance() {
        assertEquals(0L, rows.first { it.type == TxType.SALE_CASH }.accountDelta)
    }
    @Test fun periodFilterAffectsFlowsNotBalances() {
        val d = dash(rows, rows.filter { it.at <= 2 })
        assertEquals(100_000, d.salesTotal); assertEquals(0, d.salesCash); assertEquals(0, d.expenses)
        assertEquals(40_000, d.remainingOnCustomers); assertEquals(30_000, d.cash)
    }
    @Test fun reversingACollectionIsNotCountedTwice() {
        val rev = rows + row(7, TxType.RECEIPT, 60_000, 1, "أحمد", credit, reversal = true)
        val d = dash(rev)
        assertEquals(0, d.collected); assertEquals(100_000, d.remainingOnCustomers); assertEquals(100_000, d.salesCredit)
        assertEquals(-30_000, d.cash)
    }
    @Test fun partialThenFullPayment() {
        val r = listOf(row(1, TxType.SALE_CREDIT, 50_000, 1, "س", credit), row(2, TxType.RECEIPT, 20_000, 1, "س", credit), row(3, TxType.RECEIPT, 30_000, 1, "س", credit))
        assertEquals(0, dash(r).remainingOnCustomers)
        assertEquals(CustomerSummary(50_000, 50_000, 0), CustomerSummary.of(r.map { it.type to it.accountDelta }))
    }
    @Test fun creditSaleNeedsNoCashAndAllWordsAreClear() {
        assertEquals(0L, LedgerRules.effect(TxType.SALE_CREDIT, 5).cashDelta)
        assertEquals("بيع كروت آجل", TxLabels.label(TxType.SALE_CREDIT)); assertEquals("دخل للصندوق", TxLabels.label(TxType.INCOME))
        assertEquals(false, TxLabels.accountRequired(TxType.SALE_CASH)); assertEquals(true, TxLabels.accountRequired(TxType.SALE_CREDIT))
    }
}
