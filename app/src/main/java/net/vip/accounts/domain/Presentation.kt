package net.vip.accounts.domain

/** تسميات وعرض العمليات (نص + اتجاه)، منفصلة عن الواجهة كي تُختبر. */
object TxLabels {
    fun label(type: TxType, isReversal: Boolean = false): String {
        val base = when (type) {
            TxType.OWED_TO_HIM -> "نحن علينا له"
            TxType.OWED_BY_HIM -> "هو عليه لنا"
            TxType.RECEIPT -> "استلمنا منه"
            TxType.PAYMENT -> "دفعنا له"
            TxType.INCOME -> "دخل للصندوق"
            TxType.EXPENSE -> "خرج من الصندوق"
            TxType.SALE_CASH -> "بيع كروت نقدًا"
            TxType.SALE_CREDIT -> "بيع كروت آجل"
            TxType.SETTLEMENT -> "تصفية الحساب"
            TxType.TRANSFER_OUT, TxType.TRANSFER_IN -> "تحويل"
            TxType.CASH_TRANSFER_OUT, TxType.CASH_TRANSFER_IN -> "تحويل صندوق"
            TxType.CASH_DEPOSIT -> "إيداع في الصندوق"
            TxType.CASH_WITHDRAW -> "سحب من الصندوق"
            TxType.OPENING_ACCOUNT, TxType.OPENING_CASH -> "رصيد افتتاحي"
        }
        return if (isReversal) "عكس: $base" else base
    }

    /** وصف الأثر على رصيد الشخص بعد العملية، للمعاينة قبل الحفظ. */
    fun balanceWords(balance: Long, fmt: (Long) -> String): String = when {
        balance > 0 -> "نحن علينا له ${fmt(balance)}"
        balance < 0 -> "هو عليه لنا ${fmt(-balance)}"
        else -> "مسوّى (صفر)"
    }

    /** الأنواع المتاحة في شاشة الإضافة الآن؛ التسوية والتحويل لهما شاشاتهما لاحقًا. */
    val addable = listOf(
        TxType.SALE_CASH, TxType.SALE_CREDIT, TxType.RECEIPT, TxType.PAYMENT, TxType.EXPENSE, TxType.INCOME,
        TxType.OWED_BY_HIM, TxType.OWED_TO_HIM,
    )

    fun accountRequired(type: TxType) = type != TxType.INCOME && type != TxType.EXPENSE && type != TxType.SALE_CASH
}

enum class AccountSort { NAME, MOST_WE_OWE, MOST_OWED_TO_US, LAST_ACTIVITY, NEWEST }

data class AccountRow(
    val id: Long, val name: String, val phone: String?, val createdAt: Long,
    val archived: Boolean, val balances: Map<String, Long>, val lastAt: Long?,
)

object AccountListLogic {
    fun apply(
        rows: List<AccountRow>, query: String, sort: AccountSort, currency: String,
        hideZero: Boolean, showArchived: Boolean,
    ): List<AccountRow> {
        val q = query.trim()
        val qDigits = q.filter { it.isDigit() }
        val filtered = rows.filter { r ->
            (showArchived || !r.archived) &&
                (!hideZero || r.balances.values.any { it != 0L }) &&
                (q.isEmpty() || r.name.contains(q, ignoreCase = true) || (r.phone?.contains(q) == true) ||
                    (qDigits.length >= 2 && qDigits == q.replace(",", "") &&
                        r.balances.values.any { kotlin.math.abs(it).toString().contains(qDigits) }))
        }
        fun bal(r: AccountRow) = r.balances[currency] ?: 0L
        return when (sort) {
            AccountSort.NAME -> filtered.sortedBy { it.name }
            AccountSort.MOST_WE_OWE -> filtered.sortedWith(compareByDescending<AccountRow> { bal(it) }.thenBy { it.name })
            AccountSort.MOST_OWED_TO_US -> filtered.sortedWith(compareBy<AccountRow> { bal(it) }.thenBy { it.name })
            AccountSort.LAST_ACTIVITY -> filtered.sortedWith(compareByDescending<AccountRow> { it.lastAt ?: Long.MIN_VALUE }.thenBy { it.name })
            AccountSort.NEWEST -> filtered.sortedByDescending { it.createdAt }
        }
    }
}

/** نصوص موحدة بلغة واضحة بلا مصطلحات محاسبية مختصرة. */
object Words {
    const val OLD_DEBT_TYPE = "دين قديم"
    fun side(balance: Long) = if (balance < 0) "هو عليه لنا" else if (balance > 0) "نحن علينا له" else "مسوّى (صفر)"
}
