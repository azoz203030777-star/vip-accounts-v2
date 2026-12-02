package net.vip.accounts.domain

/**
 * المصدر الوحيد لمنطق الأرصدة في التطبيق.
 *
 * اصطلاح الإشارة (متفق عليه مع المالك):
 *  - accountDelta موجب = «له»  (الشخص دائن ونحن مدينون له)
 *  - accountDelta سالب = «عليه» (الشخص مدين لنا)
 *  - cashDelta موجب = دخول نقد إلى الصندوق، سالب = خروج نقد
 *
 * لا يوجد أي كود آخر في التطبيق يحسب الأرصدة؛ كل الشاشات والتقارير تقرأ
 * الأرصدة من مجموع accountDelta / cashDelta المخزّنة أو عبر [Statement].
 * جميع المبالغ أعداد صحيحة بأصغر وحدة للعملة (Long) لتفادي أخطاء الكسور.
 */
enum class TxType(val code: String) {
    OWED_TO_HIM("owed_to_him"),     // مبلغ لنا/له: نحن مدينون له، بلا حركة نقد
    OWED_BY_HIM("owed_by_him"),     // مبلغ عليه: هو مدين لنا، بلا حركة نقد
    RECEIPT("receipt"),             // استلام مبلغ منه: نقد داخل
    PAYMENT("payment"),             // دفع مبلغ له: نقد خارج
    INCOME("income"),               // إيراد: نقد داخل، والحساب اختياري
    EXPENSE("expense"),             // مصروف: نقد خارج، والحساب اختياري
    SALE_CASH("sale_cash"),         // بيع كروت نقدًا: نقد داخل، العميل اختياري ولا يتغير رصيده
    SALE_CREDIT("sale_credit"),     // بيع كروت آجل: يُضاف على رصيد العميل (هو عليه لنا) بلا حركة نقد
    SETTLEMENT("settlement"),       // تسوية: تصفير الرصيد، قيد فقط بلا نقد
    TRANSFER_OUT("transfer_out"),   // تحويل بين حسابين: الطرف المُحوِّل
    TRANSFER_IN("transfer_in"),     // تحويل بين حسابين: الطرف المستلم
    CASH_TRANSFER_OUT("cash_transfer_out"), // تحويل بين صندوقين: خروج
    CASH_TRANSFER_IN("cash_transfer_in"),   // تحويل بين صندوقين: دخول
    CASH_DEPOSIT("cash_deposit"),   // إيداع نقد في الصندوق (غير إيراد)
    CASH_WITHDRAW("cash_withdraw"), // سحب نقد من الصندوق (غير مصروف)
    OPENING_ACCOUNT("opening_account"),     // رصيد افتتاحي لحساب (موقّع)
    OPENING_CASH("opening_cash");           // رصيد افتتاحي لصندوق (موقّع)

    /** هل تُحتسب في تقارير الإيرادات/المصروفات؟ التحويلات الداخلية لا تُحتسب أبدًا. */
    val isIncome get() = this == INCOME
    val isExpense get() = this == EXPENSE
    val isTransferLeg get() = this == TRANSFER_OUT || this == TRANSFER_IN ||
        this == CASH_TRANSFER_OUT || this == CASH_TRANSFER_IN

    companion object {
        fun fromCode(code: String): TxType =
            entries.firstOrNull { it.code == code } ?: error("نوع عملية غير معروف: $code")
    }
}

/** أثر عملية واحدة. قيم موقّعة بأصغر وحدة للعملة. */
data class Effect(val accountDelta: Long, val cashDelta: Long)

open class LedgerException(message: String) : IllegalArgumentException(message)

/** تاريخ العملية يسبق تصفية الحساب: تحتاج موافقة المستخدم الصريحة قبل تسجيلها كقيد تصحيحي بتاريخ اليوم. */
class BackdatedException(val requestedAt: Long, val settlementAt: Long) :
    LedgerException("تاريخ العملية يسبق تصفية الحساب")

object LedgerRules {

    /**
     * يحسب أثر عملية. [amountMinor] دائمًا موجب.
     * [hasAccount] مطلوب فقط للإيراد والمصروف (الحساب اختياري فيهما).
     * [balanceBefore] مطلوب فقط للتسوية (رصيد الحساب بهذه العملة قبل التسوية).
     * [openingSign] +1 / -1 للرصيد الافتتاحي (له / عليه).
     */
    fun effect(
        type: TxType,
        amountMinor: Long,
        hasAccount: Boolean = true,
        balanceBefore: Long = 0,
        openingSign: Int = 1,
    ): Effect {
        if (type != TxType.SETTLEMENT && amountMinor <= 0)
            throw LedgerException("المبلغ يجب أن يكون أكبر من صفر")
        return when (type) {
            TxType.OWED_TO_HIM -> Effect(+amountMinor, 0)
            TxType.OWED_BY_HIM -> Effect(-amountMinor, 0)
            TxType.RECEIPT -> Effect(+amountMinor, +amountMinor)
            TxType.PAYMENT -> Effect(-amountMinor, -amountMinor)
            TxType.INCOME -> Effect(if (hasAccount) +amountMinor else 0, +amountMinor)
            TxType.EXPENSE -> Effect(if (hasAccount) -amountMinor else 0, -amountMinor)
            TxType.SALE_CASH -> Effect(0, +amountMinor)
            TxType.SALE_CREDIT -> Effect(-amountMinor, 0)
            TxType.SETTLEMENT -> {
                if (balanceBefore == 0L) throw LedgerException("الحساب مسوّى أصلًا، لا يوجد ما يُسوّى")
                Effect(-balanceBefore, 0)
            }
            TxType.TRANSFER_OUT -> Effect(-amountMinor, 0)
            TxType.TRANSFER_IN -> Effect(+amountMinor, 0)
            TxType.CASH_TRANSFER_OUT -> Effect(0, -amountMinor)
            TxType.CASH_TRANSFER_IN -> Effect(0, +amountMinor)
            TxType.CASH_DEPOSIT -> Effect(0, +amountMinor)
            TxType.CASH_WITHDRAW -> Effect(0, -amountMinor)
            TxType.OPENING_ACCOUNT -> {
                require(openingSign == 1 || openingSign == -1)
                Effect(openingSign * amountMinor, 0)
            }
            TxType.OPENING_CASH -> {
                require(openingSign == 1 || openingSign == -1)
                Effect(0, openingSign * amountMinor)
            }
        }
    }

    /** مبلغ التسوية المخزّن = القيمة المطلقة لأثرها. */
    fun settlementAmount(balanceBefore: Long): Long = kotlin.math.abs(balanceBefore)

    // ---------- تصنيف الرصيد ----------

    enum class Side { THEIRS /* له: نحن مدينون */, OURS /* عليه: مدين لنا */, SETTLED }

    fun sideOf(balance: Long): Side = when {
        balance > 0 -> Side.THEIRS
        balance < 0 -> Side.OURS
        else -> Side.SETTLED
    }

    /** ملخص حسابات عملة واحدة: لنا / علينا / الصافي. لا تُجمع العملات معًا أبدًا. */
    data class Totals(val owedToUs: Long, val weOwe: Long) {
        /** الصافي من وجهة نظرنا: موجب = لنا أكثر مما علينا. */
        val net get() = owedToUs - weOwe
    }

    fun totals(balancesOfOneCurrency: Collection<Long>): Totals {
        var ours = 0L
        var theirs = 0L
        for (b in balancesOfOneCurrency) if (b < 0) ours += -b else theirs += b
        return Totals(owedToUs = ours, weOwe = theirs)
    }
}

/** سطر في كشف حساب مع الرصيد بعد العملية. */
data class StatementLine(
    val entryId: Long,
    val occurredAt: Long,
    val type: TxType,
    val amountMinor: Long,
    val accountDelta: Long,
    val balanceBefore: Long,
    val balanceAfter: Long,
)

object Statement {
    data class Input(val id: Long, val occurredAt: Long, val type: TxType, val amountMinor: Long, val accountDelta: Long)

    /**
     * يبني الأرصدة الجارية لعملة واحدة. الترتيب: التاريخ ثم المعرّف، ثابت دائمًا،
     * فيتطابق الرصيد في كشف الحساب مع الرصيد في الرئيسية والتقارير.
     */
    fun build(inputs: List<Input>, openingBalance: Long = 0): List<StatementLine> {
        var running = openingBalance
        return inputs.sortedWith(compareBy({ it.occurredAt }, { it.id })).map {
            val before = running
            running += it.accountDelta
            StatementLine(it.id, it.occurredAt, it.type, it.amountMinor, it.accountDelta, before, running)
        }
    }
}

/**
 * قواعد القفل والتصحيح (قرار المالك):
 *  - لا يُعدَّل ولا يُحذف في مكانه أي قيد قبل تصفية حساب لاحقة على نفس (الحساب، العملة).
 *  - لا تُعدَّل قيود التسوية ولا قيود العكس.
 *  - التصحيح = قيد عكسي يحمل نفس المبلغ بإشارة معاكسة، ثم القيد الصحيح، بنفس معرّف التصحيح.
 *  - القيد الأصلي يبقى كما هو ولا يتغير تاريخه.
 */
object Corrections {
    data class Pos(val occurredAt: Long, val id: Long) : Comparable<Pos> {
        override fun compareTo(other: Pos) =
            compareValuesBy(this, other, { it.occurredAt }, { it.id })
    }

    /** أثر القيد العكسي: نفس الحجم بإشارة معاكسة للحساب والصندوق. */
    fun reverse(original: Effect) = Effect(-original.accountDelta, -original.cashDelta)

    enum class Lock { OPEN, SETTLED_AFTER, IS_SETTLEMENT, IS_REVERSAL, ALREADY_REVERSED, IS_TRANSFER }

    fun lockOf(
        type: TxType,
        isReversalEntry: Boolean,
        alreadyReversed: Boolean,
        position: Pos,
        settlementPositionsSameAccountCurrency: List<Pos>,
    ): Lock = when {
        isReversalEntry -> Lock.IS_REVERSAL
        alreadyReversed -> Lock.ALREADY_REVERSED
        type == TxType.SETTLEMENT -> Lock.IS_SETTLEMENT
        type.isTransferLeg -> Lock.IS_TRANSFER
        settlementPositionsSameAccountCurrency.any { it > position } -> Lock.SETTLED_AFTER
        else -> Lock.OPEN
    }

    /** يُسمح بالتعديل/الحذف المباشر فقط إن كان القيد مفتوحًا. غير ذلك: عكس وتصحيح. */
    fun canEditInPlace(lock: Lock) = lock == Lock.OPEN

    /** هل يمكن عكسه؟ (كل شيء عدا قيد عكسي أو سبق عكسه). */
    fun canReverse(lock: Lock) = lock != Lock.IS_REVERSAL && lock != Lock.ALREADY_REVERSED

    /** هل التاريخ المطلوب مسموح مباشرة (لا يسبق آخر تسوية للحساب والعملة)؟ */
    fun canPostAt(occurredAt: Long, latestSettlementAt: Long?): Boolean =
        latestSettlementAt == null || occurredAt >= latestSettlementAt

    /**
     * قاعدة التاريخ (قرار المالك): لا يُغيَّر تاريخ العملية بصمت.
     *  - Direct: يُسجَّل بتاريخه.
     *  - Adjusted: يسبق التسوية؛ لا يُسجَّل إلا بعد موافقة المستخدم، كقيد تصحيحي بتاريخ [now]،
     *    ويُحفظ تاريخ الحدوث الفعلي في actualAt ويُكتب في الملاحظات.
     */
    sealed class DatePlan {
        data class Direct(val at: Long) : DatePlan()
        data class Adjusted(val effectiveAt: Long, val actualAt: Long, val settlementAt: Long) : DatePlan()
    }

    fun planDate(requestedAt: Long, latestSettlementAt: Long?, now: Long): DatePlan =
        if (canPostAt(requestedAt, latestSettlementAt)) DatePlan.Direct(requestedAt)
        else DatePlan.Adjusted(effectiveAt = now, actualAt = requestedAt, settlementAt = latestSettlementAt!!)

    fun adjustedNote(existing: String?, actualDateText: String): String {
        val line = "قيد تصحيحي: تاريخ الحدوث الفعلي $actualDateText (قبل تصفية الحساب)"
        return if (existing.isNullOrBlank()) line else "$existing\n$line"
    }

    /** أدوار قيود سلسلة التصحيح لعرض سجل واضح. */
    enum class Role { ORIGINAL, REVERSAL, CORRECTED }

    /** مبلغ موقّع لتقارير الإيراد/المصروف: القيد العكسي يطرح. */
    fun signedAmount(amountMinor: Long, isReversalEntry: Boolean) = if (isReversalEntry) -amountMinor else amountMinor
}
