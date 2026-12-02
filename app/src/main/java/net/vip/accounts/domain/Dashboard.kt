package net.vip.accounts.domain

/** أرقام لوحة الرئيسية لعملة واحدة. كلها تُحسب من نفس الأسطر المخزّنة فتتطابق مع الكشوف والتقارير. */
data class DashboardStats(
    val currency: String,
    val salesCash: Long, val salesCredit: Long,
    val collected: Long,            // استلمنا منهم خلال الفترة (ليس مبيعات)
    val remainingOnCustomers: Long, // الرصيد الحالي المستحق لنا (كل الأحسبة بلا الدين القديم)
    val expenses: Long,             // مصروفات تشغيلية فقط، بلا سداد الدين القديم
    val oldDebtRemaining: Long, val oldDebtPaid: Long,
    val cash: Long,
) {
    val salesTotal get() = salesCash + salesCredit
    val oldDebtTotal get() = oldDebtRemaining + oldDebtPaid
}

object Dashboard {
    /**
     * [all] كل الأسطر، [period] أسطر الفترة المختارة فقط.
     * الدين القديم = حسابات نوعها [Words.OLD_DEBT_TYPE]؛ تُستثنى من المتبقي على العملاء ومن المصروفات، وسدادها دفعٌ لا مصروف.
     */
    fun build(all: List<Row>, period: List<Row>, currencies: List<String>, oldDebtType: String = Words.OLD_DEBT_TYPE): List<DashboardStats> =
        currencies.map { cur ->
            val a = all.filter { it.currency == cur }
            val p = period.filter { it.currency == cur }
            fun isOld(r: Row) = r.accountTypeName == oldDebtType
            fun sum(rows: List<Row>, t: TxType) = rows.filter { it.type == t && !isOld(it) }.sumOf(Reports::signed)
            val balances = a.filter { it.accountId != null }.groupBy { it.accountId!! }
            val customersOwe = balances.values.filter { g -> !isOld(g.first()) }.sumOf { g -> maxOf(0L, -g.sumOf { it.accountDelta }) }
            val oldRemaining = balances.values.filter { g -> isOld(g.first()) }.sumOf { g -> maxOf(0L, g.sumOf { it.accountDelta }) }
            val oldPaid = a.filter { isOld(it) && it.type == TxType.PAYMENT }.sumOf(Reports::signed)
            DashboardStats(
                cur, sum(p, TxType.SALE_CASH), sum(p, TxType.SALE_CREDIT), sum(p, TxType.RECEIPT), customersOwe,
                sum(p, TxType.EXPENSE), oldRemaining, oldPaid, a.sumOf { it.cashDelta },
            )
        }
}

/** ملخص عميل واحد (بعملة واحدة): ما أخذه، ما سدّده، المتبقي. */
data class CustomerSummary(val taken: Long, val paid: Long, val remaining: Long) {
    companion object {
        /** [entries]: (النوع، أثر الحساب) لكل قيود العميل غير المحذوفة، بما فيها القيود العكسية. */
        fun of(entries: List<Pair<TxType, Long>>): CustomerSummary {
            val taken = entries.filter { it.first == TxType.SALE_CREDIT || it.first == TxType.OWED_BY_HIM }.sumOf { -it.second }
            val paid = entries.filter { it.first == TxType.RECEIPT }.sumOf { it.second }
            val balance = entries.sumOf { it.second }
            return CustomerSummary(taken, paid, maxOf(0L, -balance))
        }
    }
}
