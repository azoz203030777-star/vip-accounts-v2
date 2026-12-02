package net.vip.accounts.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class CurrencyBalance(val currencyCode: String, val balance: Long)
data class AccountBalanceRow(val accountId: Long, val currencyCode: String, val balance: Long, val lastAt: Long)

data class RecentRow(
    val id: Long, val uuid: String, val type: String, val accountId: Long?, val accountName: String?, val currencyCode: String,
    val amountMinor: Long, val accountDelta: Long, val cashDelta: Long, val occurredAt: Long,
    val details: String?, val reversalOfUuid: String?,
)

/** سطر مسطّح لكل الحركات مع أسماء الحساب والنوع والتصنيف (للتقارير والبحث والقوائم). */
data class FlatRow(
    val id: Long, val atMs: Long, val actualAt: Long?, val type: String, val accountId: Long?, val accountName: String?,
    val accountPhone: String?, val accountTypeName: String?, val cashBoxId: Long?, val currency: String, val amount: Long,
    val accountDelta: Long, val cashDelta: Long, val categoryId: Long?, val categoryName: String?, val counterparty: String?,
    val details: String?, val notes: String?, val reversalOfUuid: String?, val transferGroupId: String?,
) {
    fun toRow() = net.vip.accounts.domain.Row(
        id, atMs, actualAt, net.vip.accounts.domain.TxType.fromCode(type), accountId, accountName, accountPhone, accountTypeName,
        cashBoxId, currency, amount, accountDelta, cashDelta, categoryId, categoryName, counterparty, details, notes,
        reversalOfUuid != null, transferGroupId,
    )
}

@Dao
interface LedgerDao {
    @Query("""SELECT e.id, e.occurredAt AS atMs, e.actualOccurredAt AS actualAt, e.type, e.accountId, a.name AS accountName,
                     a.phone AS accountPhone, t.name AS accountTypeName, e.cashBoxId, e.currencyCode AS currency,
                     e.amountMinor AS amount, e.accountDelta, e.cashDelta, e.categoryId, c.name AS categoryName,
                     e.counterparty, e.details, e.notes, e.reversalOfUuid, e.transferGroupId
              FROM ledger_entries e LEFT JOIN accounts a ON a.id = e.accountId
              LEFT JOIN account_types t ON t.id = a.typeId LEFT JOIN categories c ON c.id = e.categoryId
              WHERE e.deletedAt IS NULL ORDER BY e.occurredAt, e.id""")
    fun flatRows(): Flow<List<FlatRow>>

    @Query("SELECT COUNT(*) FROM ledger_entries WHERE categoryId=:id") suspend fun categoryUsage(id: Long): Int
    @Query("SELECT COUNT(*) FROM ledger_entries WHERE currencyCode=:code") suspend fun currencyUsage(code: String): Int
    @Query("SELECT COUNT(*) FROM ledger_entries WHERE cashBoxId=:id") suspend fun boxUsage(id: Long): Int

    /** يرجع -1 إن كان uuid مكرّرًا (ضغط الحفظ مرتين) أو الاستحقاق المتكرر موجودًا. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(e: LedgerEntryEntity): Long

    @Update suspend fun update(e: LedgerEntryEntity)

    @Query("SELECT * FROM ledger_entries WHERE id = :id")
    suspend fun byId(id: Long): LedgerEntryEntity?

    @Query("SELECT * FROM ledger_entries WHERE uuid = :uuid")
    suspend fun byUuid(uuid: String): LedgerEntryEntity?

    @Query("SELECT * FROM ledger_entries WHERE transferGroupId = :g AND deletedAt IS NULL")
    suspend fun transferLegs(g: String): List<LedgerEntryEntity>

    /** رصيد حساب بعملة: المصدر الوحيد للرصيد. */
    @Query("SELECT COALESCE(SUM(accountDelta),0) FROM ledger_entries WHERE accountId=:accountId AND currencyCode=:cur AND deletedAt IS NULL")
    suspend fun accountBalance(accountId: Long, cur: String): Long

    @Query("""SELECT accountId, currencyCode, SUM(accountDelta) AS balance, MAX(occurredAt) AS lastAt
              FROM ledger_entries WHERE accountId IS NOT NULL AND deletedAt IS NULL GROUP BY accountId, currencyCode""")
    fun allAccountBalances(): Flow<List<AccountBalanceRow>>

    /** رصيد النقد لكل عملة عبر كل الصناديق. */
    @Query("""SELECT currencyCode, COALESCE(SUM(cashDelta),0) AS balance FROM ledger_entries
              WHERE cashBoxId IS NOT NULL AND deletedAt IS NULL GROUP BY currencyCode""")
    fun allCashBalances(): Flow<List<CurrencyBalance>>

    @Query("""SELECT currencyCode, COALESCE(SUM(cashDelta),0) AS balance FROM ledger_entries
              WHERE cashBoxId=:boxId AND deletedAt IS NULL GROUP BY currencyCode""")
    fun cashBalances(boxId: Long): Flow<List<CurrencyBalance>>

    @Query("SELECT * FROM ledger_entries WHERE accountId=:accountId AND deletedAt IS NULL ORDER BY occurredAt, id")
    fun accountEntries(accountId: Long): Flow<List<LedgerEntryEntity>>

    @Query("""SELECT e.id, e.uuid, e.type, e.accountId, a.name AS accountName, e.currencyCode, e.amountMinor, e.accountDelta,
                     e.cashDelta, e.occurredAt, e.details, e.reversalOfUuid
              FROM ledger_entries e LEFT JOIN accounts a ON a.id = e.accountId
              WHERE e.deletedAt IS NULL ORDER BY e.occurredAt DESC, e.id DESC LIMIT :n""")
    fun recent(n: Int): Flow<List<RecentRow>>

    /** مجموع الإيرادات أو المصروفات في فترة؛ القيد العكسي يُطرح. */
    @Query("""SELECT currencyCode,
                     COALESCE(SUM(CASE WHEN reversalOfUuid IS NULL THEN amountMinor ELSE -amountMinor END),0) AS balance
              FROM ledger_entries WHERE type=:type AND occurredAt BETWEEN :from AND :to AND deletedAt IS NULL
              GROUP BY currencyCode""")
    fun sumByType(type: String, from: Long, to: Long): Flow<List<CurrencyBalance>>

    @Query("""SELECT COUNT(*) FROM ledger_entries WHERE accountId=:accountId AND currencyCode=:cur AND type='settlement'
              AND deletedAt IS NULL AND (occurredAt > :at OR (occurredAt = :at AND id > :id))""")
    suspend fun settlementsAfter(accountId: Long, cur: String, at: Long, id: Long): Int

    @Query("""SELECT MAX(occurredAt) FROM ledger_entries WHERE accountId=:accountId AND currencyCode=:cur
              AND type='settlement' AND deletedAt IS NULL""")
    suspend fun latestSettlementAt(accountId: Long, cur: String): Long?

    @Query("SELECT COUNT(*) FROM ledger_entries WHERE reversalOfUuid=:uuid")
    suspend fun reversalCount(uuid: String): Int

    @Query("SELECT * FROM ledger_entries WHERE correctionGroupId=:g ORDER BY id")
    suspend fun correctionGroup(g: String): List<LedgerEntryEntity>

    @Query("SELECT * FROM ledger_entries WHERE reversalOfUuid=:uuid LIMIT 1")
    suspend fun reversalOf(uuid: String): LedgerEntryEntity?

    @Query("SELECT COUNT(*) FROM ledger_entries WHERE deletedAt IS NULL")
    suspend fun countAll(): Int
}

@Dao
interface RefDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAccount(a: AccountEntity): Long
    @Update suspend fun updateAccount(a: AccountEntity)
    @Query("SELECT * FROM accounts ORDER BY name") fun accounts(): Flow<List<AccountEntity>>
    @Query("SELECT * FROM accounts WHERE id=:id") fun accountFlow(id: Long): Flow<AccountEntity?>
    @Query("SELECT * FROM accounts WHERE id=:id") suspend fun account(id: Long): AccountEntity?
    @Query("SELECT * FROM accounts WHERE archived=0 AND (name LIKE '%'||:q||'%' OR phone LIKE '%'||:q||'%') ORDER BY name LIMIT 20")
    suspend fun searchAccounts(q: String): List<AccountEntity>

    @Query("SELECT * FROM currencies WHERE isActive=1 ORDER BY isDefault DESC, code") fun currencies(): Flow<List<CurrencyEntity>>
    @Query("SELECT * FROM currencies WHERE isActive=1 ORDER BY isDefault DESC, code") suspend fun currenciesNow(): List<CurrencyEntity>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertCurrency(c: CurrencyEntity)

    @Query("SELECT * FROM account_types WHERE archived=0 ORDER BY id") fun accountTypes(): Flow<List<AccountTypeEntity>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAccountType(t: AccountTypeEntity): Long

    @Query("SELECT * FROM categories WHERE archived=0 ORDER BY kind, name") fun categories(): Flow<List<CategoryEntity>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertCategory(c: CategoryEntity): Long

    @Query("SELECT * FROM cash_boxes WHERE archived=0 ORDER BY id") fun cashBoxes(): Flow<List<CashBoxEntity>>
    @Query("SELECT * FROM cash_boxes WHERE archived=0 ORDER BY id LIMIT 1") suspend fun mainCashBox(): CashBoxEntity?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertCashBox(b: CashBoxEntity): Long

    @Query("SELECT * FROM currencies ORDER BY isDefault DESC, code") fun allCurrencies(): Flow<List<CurrencyEntity>>
    @Update suspend fun updateCurrency(c: CurrencyEntity)
    @Query("UPDATE currencies SET isDefault = (code = :code)") suspend fun setDefaultCurrency(code: String)
    @Query("SELECT COUNT(*) FROM accounts WHERE typeId=:id") suspend fun accountsOfType(id: Long): Int
    @Update suspend fun updateAccountType(t: AccountTypeEntity)
    @Query("DELETE FROM account_types WHERE id=:id") suspend fun deleteAccountType(id: Long)
    @Query("SELECT * FROM account_types ORDER BY id") fun allAccountTypes(): Flow<List<AccountTypeEntity>>
    @Query("SELECT * FROM categories ORDER BY kind, name") fun allCategories(): Flow<List<CategoryEntity>>
    @Update suspend fun updateCategory(c: CategoryEntity)
    @Query("DELETE FROM categories WHERE id=:id") suspend fun deleteCategory(id: Long)
    @Query("SELECT * FROM cash_boxes ORDER BY id") fun allCashBoxes(): Flow<List<CashBoxEntity>>
    @Update suspend fun updateCashBox(b: CashBoxEntity)

    @Insert suspend fun insertRule(r: RecurringRuleEntity): Long
    @Update suspend fun updateRule(r: RecurringRuleEntity)
    @Query("SELECT * FROM recurring_rules ORDER BY id DESC") fun rules(): Flow<List<RecurringRuleEntity>>
    @Query("SELECT * FROM recurring_rules WHERE active=1") suspend fun activeRules(): List<RecurringRuleEntity>
    @Query("DELETE FROM recurring_rules WHERE id=:id") suspend fun deleteRule(id: Long)

    @Insert suspend fun audit(a: AuditEntity)
    @Query("SELECT * FROM audit_log WHERE entryUuid=:uuid ORDER BY id") suspend fun auditFor(uuid: String): List<AuditEntity>

    @Query("SELECT * FROM settings WHERE `key`=:k") suspend fun setting(k: String): SettingEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSetting(s: SettingEntity)
}

@Database(
    entities = [
        CurrencyEntity::class, AccountTypeEntity::class, AccountEntity::class, CashBoxEntity::class,
        CategoryEntity::class, LedgerEntryEntity::class, RecurringRuleEntity::class,
        AuditEntity::class, SettingEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun ledger(): LedgerDao
    abstract fun ref(): RefDao
}
