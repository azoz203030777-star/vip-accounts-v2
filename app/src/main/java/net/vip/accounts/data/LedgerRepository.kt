package net.vip.accounts.data

import androidx.room.withTransaction
import net.vip.accounts.domain.BackdatedException
import net.vip.accounts.domain.Corrections
import net.vip.accounts.domain.LedgerException
import net.vip.accounts.domain.LedgerRules
import net.vip.accounts.domain.TxType
import org.json.JSONObject
import java.util.UUID

/** طلب تسجيل عملية. uuid يُولَّد عند فتح الشاشة، فيُتجاهَل أي حفظ مكرر لنفس الطلب. */
data class PostRequest(
    val uuid: String = UUID.randomUUID().toString(),
    val type: TxType,
    val accountId: Long? = null,
    val cashBoxId: Long? = null,
    val currencyCode: String,
    val amountMinor: Long,
    val occurredAt: Long,
    val categoryId: Long? = null,
    val counterparty: String? = null,
    val details: String? = null,
    val notes: String? = null,
    val receiptPath: String? = null,
    /** موافقة المستخدم على تسجيل عملية تسبق تصفية الحساب كقيد تصحيحي بتاريخ اليوم. */
    val confirmBackdate: Boolean = false,
    /** يُستخدم داخليًا في التصحيح لحفظ تاريخ حدوث الأصل. */
    val actualOccurredAt: Long? = null,
)

fun LedgerEntryEntity.toAuditJson(): String = JSONObject().apply {
    put("uuid", uuid); put("type", type); put("accountId", accountId ?: JSONObject.NULL)
    put("cashBoxId", cashBoxId ?: JSONObject.NULL); put("currency", currencyCode)
    put("amountMinor", amountMinor); put("accountDelta", accountDelta); put("cashDelta", cashDelta)
    put("occurredAt", occurredAt); put("actualOccurredAt", actualOccurredAt ?: JSONObject.NULL); put("categoryId", categoryId ?: JSONObject.NULL)
    put("details", details ?: JSONObject.NULL); put("notes", notes ?: JSONObject.NULL)
    put("reversalOf", reversalOfUuid ?: JSONObject.NULL); put("correctionGroup", correctionGroupId ?: JSONObject.NULL)
}.toString()

/**
 * نقطة الكتابة الوحيدة في دفتر الحركات. كل شيء داخل معاملة قاعدة بيانات واحدة:
 * إما أن تُحفظ العملية كاملة (وطرفا التحويل معًا) أو لا يُحفظ شيء.
 */
class LedgerRepository(private val db: AppDatabase, private val now: () -> Long = System::currentTimeMillis) {
    private val ledger get() = db.ledger()
    private val ref get() = db.ref()

    // ---------------- التسجيل ----------------

    suspend fun post(r: PostRequest): Long = db.withTransaction { postInner(r, correctionGroup = null) }

    private suspend fun postInner(r: PostRequest, correctionGroup: String?, rule: RecurringRuleEntity? = null, ruleDate: String? = null): Long {
        ledger.byUuid(r.uuid)?.let { return it.id } // نفس الطلب حُفظ سابقًا
        val e = withDatePlan(r).copy(correctionGroupId = correctionGroup, recurringRuleId = rule?.id, recurringDate = ruleDate)
        val id = ledger.insert(e)
        if (id == -1L) throw LedgerException("تعذر حفظ العملية")
        ref.audit(AuditEntity(entryUuid = e.uuid, action = "create", at = now(), newJson = e.toAuditJson()))
        return id
    }

    /**
     * يطبّق قاعدة التاريخ: إن سبق التاريخ آخر تسوية للحساب يُرمى BackdatedException ليُبلَّغ المستخدم،
     * وبعد موافقته (confirmBackdate) يُسجَّل بتاريخ اليوم مع حفظ التاريخ الفعلي في الملاحظات والحقل actualOccurredAt.
     */
    private suspend fun withDatePlan(r: PostRequest): LedgerEntryEntity {
        val latest = r.accountId?.let { ledger.latestSettlementAt(it, r.currencyCode) }
        return when (val plan = Corrections.planDate(r.occurredAt, latest, now())) {
            is Corrections.DatePlan.Direct -> buildEntry(r).copy(actualOccurredAt = r.actualOccurredAt)
            is Corrections.DatePlan.Adjusted -> {
                if (!r.confirmBackdate) throw BackdatedException(r.occurredAt, plan.settlementAt)
                buildEntry(r.copy(
                    occurredAt = plan.effectiveAt,
                    notes = Corrections.adjustedNote(r.notes, fmtDay(plan.actualAt)),
                )).copy(actualOccurredAt = plan.actualAt)
            }
        }
    }

    private fun fmtDay(ms: Long) = java.text.SimpleDateFormat("dd-MM-yyyy", java.util.Locale.ENGLISH).format(java.util.Date(ms))

    /** حماية صارمة للتسوية والتحويل (لا يوجد فيهما مسار تصحيحي بعد). */
    private suspend fun guardBackdating(accountId: Long?, cur: String, at: Long) {
        if (accountId == null) return
        if (!Corrections.canPostAt(at, ledger.latestSettlementAt(accountId, cur)))
            throw LedgerException("هذا الحساب سُوّي بعد هذا التاريخ. سجّل العملية بتاريخ اليوم أو بعد التسوية.")
    }

    /** إنشاء حساب مع رصيد افتتاحي اختياري (يُسجَّل كحركة، لا كحقل منفصل). */
    suspend fun createAccount(
        account: AccountEntity,
        openingMinor: Long = 0, openingSign: Int = 1, openingCurrency: String? = null,
    ): Long = db.withTransaction {
        val id = ref.insertAccount(account)
        if (id == -1L) throw LedgerException("الحساب موجود مسبقًا")
        if (openingMinor > 0) {
            val cur = openingCurrency ?: account.defaultCurrency ?: throw LedgerException("حدّد عملة الرصيد الافتتاحي")
            val eff = LedgerRules.effect(TxType.OPENING_ACCOUNT, openingMinor, openingSign = openingSign)
            val t = now()
            val e = LedgerEntryEntity(
                uuid = account.uuid + "-opening", type = TxType.OPENING_ACCOUNT.code, accountId = id,
                currencyCode = cur, amountMinor = openingMinor, accountDelta = eff.accountDelta,
                cashDelta = eff.cashDelta, occurredAt = account.createdAt, details = "رصيد افتتاحي",
                createdAt = t, updatedAt = t,
            )
            ledger.insert(e)
            ref.audit(AuditEntity(entryUuid = e.uuid, action = "create", at = t, newJson = e.toAuditJson()))
        }
        id
    }

    /** تسوية: يُحسب الرصيد داخل نفس المعاملة، ويُسجَّل قيد معاكس بلا حركة نقد (قرار المالك). */
    suspend fun settle(uuid: String, accountId: Long, currency: String, at: Long, details: String? = null): Long =
        db.withTransaction {
            ledger.byUuid(uuid)?.let { return@withTransaction it.id }
            guardBackdating(accountId, currency, at)
            val before = ledger.accountBalance(accountId, currency)
            val eff = LedgerRules.effect(TxType.SETTLEMENT, LedgerRules.settlementAmount(before), balanceBefore = before)
            val t = now()
            val e = LedgerEntryEntity(
                uuid = uuid, type = TxType.SETTLEMENT.code, accountId = accountId, currencyCode = currency,
                amountMinor = LedgerRules.settlementAmount(before), accountDelta = eff.accountDelta,
                cashDelta = eff.cashDelta, occurredAt = at, details = details ?: "تصفية حساب (الرصيد قبل: $before)",
                createdAt = t, updatedAt = t,
            )
            val id = ledger.insert(e)
            ref.audit(AuditEntity(entryUuid = uuid, action = "create", at = t, newJson = e.toAuditJson()))
            id
        }

    /** تحويل بين حسابين: طرفان بمعرف تحويل موحد، أو لا شيء. */
    suspend fun transfer(
        uuidBase: String, fromAccountId: Long, toAccountId: Long, currency: String,
        amountMinor: Long, at: Long, details: String? = null,
    ): String = db.withTransaction {
        if (fromAccountId == toAccountId) throw LedgerException("لا يمكن التحويل إلى نفس الحساب")
        val group = uuidBase
        if (ledger.transferLegs(group).isNotEmpty()) return@withTransaction group
        guardBackdating(fromAccountId, currency, at); guardBackdating(toAccountId, currency, at)
        for ((suffix, type, acc) in listOf(
            Triple("-out", TxType.TRANSFER_OUT, fromAccountId),
            Triple("-in", TxType.TRANSFER_IN, toAccountId),
        )) {
            val eff = LedgerRules.effect(type, amountMinor)
            val t = now()
            val leg = LedgerEntryEntity(
                uuid = group + suffix, type = type.code, accountId = acc, currencyCode = currency,
                amountMinor = amountMinor, accountDelta = eff.accountDelta, cashDelta = eff.cashDelta,
                occurredAt = at, details = details, transferGroupId = group, createdAt = t, updatedAt = t,
            )
            if (ledger.insert(leg) == -1L) throw LedgerException("فشل حفظ طرف التحويل")
            ref.audit(AuditEntity(entryUuid = leg.uuid, action = "create", at = t, newJson = leg.toAuditJson()))
        }
        group
    }

    // ---------------- الصناديق ----------------

    suspend fun createCashBox(name: String, openingMinor: Long, currency: String?): Long = db.withTransaction {
        if (name.isBlank()) throw LedgerException("اسم الصندوق مطلوب")
        val t = now()
        val uuid = UUID.randomUUID().toString()
        val id = ref.insertCashBox(CashBoxEntity(uuid = uuid, name = name.trim(), createdAt = t))
        if (openingMinor > 0) {
            val cur = currency ?: throw LedgerException("حدّد العملة")
            postInner(PostRequest(uuid = "$uuid-opening", type = TxType.OPENING_CASH, cashBoxId = id, currencyCode = cur,
                amountMinor = openingMinor, occurredAt = t, details = "رصيد افتتاحي للصندوق"), null)
        }
        id
    }

    /** تحويل نقد بين صندوقين: طرفان بمعرّف موحّد داخل معاملة واحدة، ولا يُحتسب إيرادًا ولا مصروفًا. */
    suspend fun cashTransfer(uuidBase: String, fromBox: Long, toBox: Long, currency: String, amountMinor: Long, at: Long, details: String?): String =
        db.withTransaction {
            if (fromBox == toBox) throw LedgerException("اختر صندوقين مختلفين")
            if (ledger.transferLegs(uuidBase).isNotEmpty()) return@withTransaction uuidBase
            for ((suffix, type, box) in listOf(Triple("-out", TxType.CASH_TRANSFER_OUT, fromBox), Triple("-in", TxType.CASH_TRANSFER_IN, toBox))) {
                val eff = LedgerRules.effect(type, amountMinor)
                val t = now()
                val leg = LedgerEntryEntity(uuid = uuidBase + suffix, type = type.code, cashBoxId = box, currencyCode = currency,
                    amountMinor = amountMinor, accountDelta = eff.accountDelta, cashDelta = eff.cashDelta, occurredAt = at, details = details,
                    transferGroupId = uuidBase, createdAt = t, updatedAt = t)
                if (ledger.insert(leg) == -1L) throw LedgerException("فشل حفظ طرف التحويل")
                ref.audit(AuditEntity(entryUuid = leg.uuid, action = "create", at = t, newJson = leg.toAuditJson()))
            }
            uuidBase
        }

    // ---------------- التكرار التلقائي ----------------

    /** يولّد الاستحقاقات المتأخرة حتى [today]. آمن للتكرار: معرّف ثابت لكل استحقاق + فهرس فريد (حتى لو حُذف القيد المولَّد). */
    suspend fun runRecurring(today: java.time.LocalDate = java.time.LocalDate.now()): Int = db.withTransaction {
        var created = 0
        val box = ref.mainCashBox()
        for (rule in ref.activeRules()) {
            val dates = net.vip.accounts.domain.Recurrence.dueDates(
                java.time.LocalDate.parse(rule.startDate), rule.endDate?.let { java.time.LocalDate.parse(it) },
                net.vip.accounts.domain.Freq.of(rule.frequency), today)
            for (d in dates) {
                val uuid = "rec-${rule.id}-$d"
                if (ledger.byUuid(uuid) != null) continue
                val at = d.atTime(9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                try {
                    postInner(PostRequest(uuid = uuid, type = TxType.fromCode(rule.type), accountId = rule.accountId,
                        cashBoxId = rule.cashBoxId ?: box?.id, currencyCode = rule.currencyCode, amountMinor = rule.amountMinor,
                        occurredAt = at, categoryId = rule.categoryId, details = rule.details ?: "عملية متكررة", confirmBackdate = true),
                        null, rule, d.toString())
                    created++
                } catch (e: LedgerException) { /* يتخطى الاستحقاق المعطوب دون إيقاف البقية */ }
            }
        }
        created
    }

    // ---------------- القفل ----------------

    suspend fun lockOf(e: LedgerEntryEntity): Corrections.Lock {
        val after = if (e.accountId != null)
            ledger.settlementsAfter(e.accountId, e.currencyCode, e.occurredAt, e.id) else 0
        // نمرّر قائمة بموضع وهمي لاحق إن وُجدت تصفية حساب لاحقة (الاستعلام قام بالمقارنة)
        val positions = if (after > 0) listOf(Corrections.Pos(Long.MAX_VALUE, Long.MAX_VALUE)) else emptyList()
        return Corrections.lockOf(
            TxType.fromCode(e.type), e.reversalOfUuid != null, ledger.reversalCount(e.uuid) > 0,
            Corrections.Pos(e.occurredAt, e.id), positions,
        )
    }

    // ---------------- تعديل / حذف مباشر (للقيود المفتوحة فقط) ----------------

    suspend fun editInPlace(entryId: Long, r: PostRequest) = db.withTransaction {
        val old = ledger.byId(entryId)?.takeIf { it.deletedAt == null } ?: throw LedgerException("العملية غير موجودة")
        val lock = lockOf(old)
        if (!Corrections.canEditInPlace(lock)) throw LedgerException(lockMessage(lock))
        val fresh = withDatePlan(r.copy(uuid = old.uuid))
        val t = now()
        val upd = fresh.copy(id = old.id, createdAt = old.createdAt, updatedAt = t, correctionGroupId = old.correctionGroupId)
        ledger.update(upd)
        ref.audit(AuditEntity(entryUuid = old.uuid, action = "update", at = t, oldJson = old.toAuditJson(), newJson = upd.toAuditJson()))
    }

    suspend fun softDelete(entryId: Long) = db.withTransaction {
        val e = ledger.byId(entryId)?.takeIf { it.deletedAt == null } ?: return@withTransaction
        val lock = lockOf(e)
        if (lock != Corrections.Lock.OPEN && lock != Corrections.Lock.IS_TRANSFER)
            throw LedgerException(lockMessage(lock))
        if (e.transferGroupId != null && ledger.transferLegs(e.transferGroupId).any { lockOf(it) != Corrections.Lock.IS_TRANSFER })
            throw LedgerException("لا يمكن حذف هذا التحويل لوجود تصفية حساب لاحقة، استخدم العكس")
        val targets = e.transferGroupId?.let { ledger.transferLegs(it) } ?: listOf(e)
        val t = now()
        for (x in targets) {
            ledger.update(x.copy(deletedAt = t, updatedAt = t))
            ref.audit(AuditEntity(entryUuid = x.uuid, action = "delete", at = t, oldJson = x.toAuditJson()))
        }
    }

    // ---------------- التصحيح بالعكس ----------------

    /**
     * يعكس قيدًا (أو طرفي تحويل) بقيد معاكس مؤرَّخ في [at] (تاريخ التصحيح، لا تاريخ الأصل).
     * يُرجع معرّف مجموعة التصحيح. idempotent: uuid العكس = uuid الأصل + "-rev".
     */
    suspend fun reverse(entryId: Long, at: Long = now(), reason: String? = null, group: String = UUID.randomUUID().toString()): String =
        db.withTransaction {
            val e = ledger.byId(entryId)?.takeIf { it.deletedAt == null } ?: throw LedgerException("العملية غير موجودة")
            val lock = lockOf(e)
            if (!Corrections.canReverse(lock)) throw LedgerException(lockMessage(lock))
            val targets = e.transferGroupId?.let { ledger.transferLegs(it) } ?: listOf(e)
            for (x in targets) {
                val eff = Corrections.reverse(net.vip.accounts.domain.Effect(x.accountDelta, x.cashDelta))
                val t = now()
                val rev = x.copy(
                    id = 0, uuid = x.uuid + "-rev", accountDelta = eff.accountDelta, cashDelta = eff.cashDelta,
                    occurredAt = at, reversalOfUuid = x.uuid, correctionGroupId = group,
                    details = "عكس: " + (reason ?: x.details ?: ""), notes = reason, createdAt = t, updatedAt = t,
                    transferGroupId = x.transferGroupId?.let { "$it-rev" }, recurringRuleId = null, recurringDate = null,
                )
                if (ledger.insert(rev) == -1L) throw LedgerException("تم عكس هذه العملية مسبقًا")
                ref.audit(AuditEntity(entryUuid = rev.uuid, action = "reverse", at = t, oldJson = x.toAuditJson(), newJson = rev.toAuditJson()))
            }
            group
        }

    /** تصحيح = عكس الأصل ثم تسجيل القيد الصحيح بتاريخ التصحيح، بنفس معرّف المجموعة. ذرّي. */
    suspend fun correct(entryId: Long, corrected: PostRequest, reason: String? = null): String = db.withTransaction {
        val at = now()
        val group = UUID.randomUUID().toString()
        val orig = ledger.byId(entryId) ?: throw LedgerException("العملية غير موجودة")
        reverse(entryId, at, reason, group)
        // القيد الصحيح يُسجَّل بتاريخ التصحيح (اليوم)، ويحتفظ بتاريخ حدوث الأصل في actualOccurredAt
        val actual = orig.actualOccurredAt ?: orig.occurredAt
        postInner(
            corrected.copy(occurredAt = at, actualOccurredAt = if (actual < at) actual else null, confirmBackdate = true),
            correctionGroup = group,
        )
        group
    }

    data class TrailItem(val role: Corrections.Role, val entry: LedgerEntryEntity)

    /**
     * سجل التصحيح لقيد: الأصل (بتاريخه الأصلي) ← القيد العكسي ← القيد الصحيح، كلٌّ بتاريخه.
     * يعمل من أي قيد في السلسلة. يرجع قائمة فارغة إن لم يكن القيد جزءًا من تصحيح.
     */
    suspend fun correctionTrail(e: LedgerEntryEntity): List<TrailItem> {
        val group = e.correctionGroupId ?: ledger.reversalOf(e.uuid)?.correctionGroupId ?: return emptyList()
        val inGroup = ledger.correctionGroup(group)
        val items = ArrayList<TrailItem>()
        for (x in inGroup.filter { it.reversalOfUuid != null }) {
            ledger.byUuid(x.reversalOfUuid!!)?.let { items += TrailItem(Corrections.Role.ORIGINAL, it) }
            items += TrailItem(Corrections.Role.REVERSAL, x)
        }
        inGroup.filter { it.reversalOfUuid == null }.forEach { items += TrailItem(Corrections.Role.CORRECTED, it) }
        return items
    }

    private fun lockMessage(l: Corrections.Lock) = when (l) {
        Corrections.Lock.SETTLED_AFTER -> "العملية قبل تصفية حساب لاحقة، لا تُعدَّل. استخدم «عكس وتصحيح»."
        Corrections.Lock.IS_SETTLEMENT -> "قيد تصفية الحساب لا يُعدَّل. يمكن عكسه فقط."
        Corrections.Lock.IS_REVERSAL -> "هذا قيد عكسي ولا يُعدَّل."
        Corrections.Lock.ALREADY_REVERSED -> "تم عكس هذه العملية مسبقًا."
        Corrections.Lock.IS_TRANSFER -> "تعديل التحويل يتم بعكسه وإنشاء تحويل جديد."
        Corrections.Lock.OPEN -> ""
    }

    private fun buildEntry(r: PostRequest): LedgerEntryEntity {
        when (r.type) {
            TxType.SETTLEMENT -> throw LedgerException("استخدم settle()")
            TxType.TRANSFER_OUT, TxType.TRANSFER_IN -> throw LedgerException("استخدم transfer()")
            else -> {}
        }
        val needsAccount = r.type in setOf(TxType.OWED_TO_HIM, TxType.OWED_BY_HIM, TxType.RECEIPT, TxType.PAYMENT, TxType.SALE_CREDIT)
        if (needsAccount && r.accountId == null) throw LedgerException("اختر الحساب")
        val cashRelevant = r.type in setOf(
            TxType.RECEIPT, TxType.PAYMENT, TxType.INCOME, TxType.EXPENSE, TxType.SALE_CASH,
            TxType.CASH_TRANSFER_IN, TxType.CASH_TRANSFER_OUT, TxType.OPENING_CASH, TxType.CASH_DEPOSIT, TxType.CASH_WITHDRAW,
        )
        if (cashRelevant && r.cashBoxId == null) throw LedgerException("اختر الصندوق")
        val eff = LedgerRules.effect(r.type, r.amountMinor, hasAccount = r.accountId != null)
        val t = now()
        return LedgerEntryEntity(
            uuid = r.uuid, type = r.type.code, accountId = r.accountId,
            cashBoxId = if (cashRelevant) r.cashBoxId else null,
            currencyCode = r.currencyCode, amountMinor = r.amountMinor,
            accountDelta = eff.accountDelta, cashDelta = eff.cashDelta, occurredAt = r.occurredAt,
            categoryId = r.categoryId, counterparty = r.counterparty, details = r.details,
            notes = r.notes, receiptPath = r.receiptPath, createdAt = t, updatedAt = t,
        )
    }
}
