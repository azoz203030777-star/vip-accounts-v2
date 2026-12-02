package net.vip.accounts.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** كل الجداول تملك id ثابتًا + uuid فريدًا (للنسخ الاحتياطي ومنع التكرار). */

@Entity(tableName = "currencies")
data class CurrencyEntity(
    @PrimaryKey val code: String,          // YER, USD, SAR
    val name: String,
    val symbol: String,
    val decimals: Int,                     // YER=0, USD=2, SAR=2
    val isDefault: Boolean = false,
    val isActive: Boolean = true,
)

@Entity(tableName = "account_types")
data class AccountTypeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val archived: Boolean = false,
)

@Entity(
    tableName = "accounts",
    indices = [Index("uuid", unique = true), Index("name"), Index("phone"), Index("typeId")],
    foreignKeys = [ForeignKey(AccountTypeEntity::class, ["id"], ["typeId"], onDelete = ForeignKey.RESTRICT)],
)
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val name: String,                      // الحقل الإلزامي الوحيد
    val phone: String? = null,
    val typeId: Long? = null,
    val description: String? = null,
    val address: String? = null,
    val defaultCurrency: String? = null,
    val notes: String? = null,
    val isDistributor: Boolean = false,
    val archived: Boolean = false,         // أرشفة بدل الحذف
    val createdAt: Long,
)

@Entity(tableName = "cash_boxes", indices = [Index("uuid", unique = true)])
data class CashBoxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val name: String,
    val archived: Boolean = false,
    val createdAt: Long,
)

@Entity(tableName = "categories", indices = [Index("uuid", unique = true)])
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val name: String,
    val kind: String,                      // "income" | "expense"
    val colorHex: String? = null,
    val icon: String? = null,
    val archived: Boolean = false,         // تُؤرشف إن كانت مستخدمة، وتُحذف إن لم تكن
)

/**
 * جدول الحركات الوحيد. الرصيد = SUM(accountDelta) لكل (حساب، عملة)،
 * ورصيد الصندوق = SUM(cashDelta) لكل (صندوق، عملة). لا أرصدة مخزّنة منفصلة.
 * الحذف منطقي (deletedAt) ويُسجَّل في audit_log.
 */
@Entity(
    tableName = "ledger_entries",
    indices = [
        Index("uuid", unique = true),                       // يمنع تكرار الحفظ عند الضغط المتعدد
        Index("accountId", "currencyCode", "occurredAt"),
        Index("cashBoxId", "currencyCode"),
        Index("occurredAt"),
        Index("transferGroupId"),
        Index("recurringRuleId", "recurringDate", unique = true), // يمنع تكرار العمليات المتكررة
        Index("reversalOfUuid", unique = true),                   // القيد لا يُعكس إلا مرة واحدة
        Index("correctionGroupId"),
    ],
)
data class LedgerEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val type: String,                      // TxType.code
    val accountId: Long? = null,
    val cashBoxId: Long? = null,
    val currencyCode: String,
    val amountMinor: Long,                 // موجب دائمًا
    val accountDelta: Long,                // موقّع، يُحسب فقط عبر LedgerRules
    val cashDelta: Long,                   // موقّع، يُحسب فقط عبر LedgerRules
    val occurredAt: Long,
    val categoryId: Long? = null,
    val counterparty: String? = null,      // الجهة المستفيدة / مصدر الإيراد
    val details: String? = null,
    val notes: String? = null,
    val receiptPath: String? = null,
    val transferGroupId: String? = null,   // معرف موحد لطرفي التحويل
    val recurringRuleId: Long? = null,
    val recurringDate: String? = null,     // yyyy-MM-dd لتاريخ الاستحقاق
    val actualOccurredAt: Long? = null,    // تاريخ الحدوث الفعلي إن سُجِّل كقيد تصحيحي بتاريخ اليوم
    val reversalOfUuid: String? = null,    // إن كان قيدًا عكسيًا: uuid القيد الأصلي
    val correctionGroupId: String? = null, // يربط القيد الأصلي/العكسي/الصحيح معًا
    val deletedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "recurring_rules")
data class RecurringRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val accountId: Long? = null,
    val cashBoxId: Long? = null,
    val currencyCode: String,
    val amountMinor: Long,
    val categoryId: Long? = null,
    val details: String? = null,
    val frequency: String,                 // daily|weekly|monthly|yearly
    val startDate: String,
    val endDate: String? = null,
    val active: Boolean = true,
)

@Entity(tableName = "audit_log", indices = [Index("entryUuid")])
data class AuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryUuid: String,
    val action: String,                    // create | update | delete | restore
    val at: Long,
    val oldJson: String? = null,
    val newJson: String? = null,
)

@Entity(tableName = "settings")
data class SettingEntity(@PrimaryKey val key: String, val value: String)
