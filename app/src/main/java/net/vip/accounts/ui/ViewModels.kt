package net.vip.accounts.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.vip.accounts.AppContainer
import net.vip.accounts.data.*
import net.vip.accounts.domain.*
import java.util.Calendar
import java.util.UUID

@Suppress("UNCHECKED_CAST")
inline fun <reified T : ViewModel> vmFactory(crossinline make: () -> T) = object : ViewModelProvider.Factory {
    override fun <V : ViewModel> create(modelClass: Class<V>): V = make() as V
}

fun dayRange(now: Long = System.currentTimeMillis()): Pair<Long, Long> {
    val c = Calendar.getInstance().apply {
        timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    val start = c.timeInMillis
    c.add(Calendar.DAY_OF_MONTH, 1)
    return start to (c.timeInMillis - 1)
}

/** ينشئ حساب مع رصيد افتتاحي اختياري. يرجع الرقم أو رسالة خطأ. */
suspend fun createAccountFrom(
    c: AppContainer, name: String, phone: String, typeId: Long?, currency: String?,
    openingText: String, openingSign: Int, currencies: List<CurrencyEntity>,
): Pair<Long?, String?> {
    c.ready.join()
    val n = name.trim()
    if (n.isEmpty()) return null to "اسم الحساب مطلوب"
    var opening = 0L
    if (openingText.isNotBlank()) {
        val cur = currencies.firstOrNull { it.code == currency } ?: return null to "اختر العملة"
        opening = MoneyFormat.parse(openingText, cur.decimals) ?: return null to "الرصيد الافتتاحي غير صحيح"
    }
    return try {
        val now = System.currentTimeMillis()
        val id = c.repo.createAccount(
            AccountEntity(uuid = UUID.randomUUID().toString(), name = n, phone = phone.trim().ifEmpty { null },
                typeId = typeId, defaultCurrency = currency, createdAt = now),
            openingMinor = opening, openingSign = openingSign, openingCurrency = currency,
        )
        id to null
    } catch (e: LedgerException) { null to e.message }
}

// ---------------------------------------------------------------- الرئيسية

data class HomeState(
    val loaded: Boolean = false,
    val currencies: Map<String, CurrencyEntity> = emptyMap(),
    val summaries: List<CurrencySummary> = emptyList(),
    val recent: List<RecentRow> = emptyList(),
    val todayIncome: Map<String, Long> = emptyMap(),
    val todayExpense: Map<String, Long> = emptyMap(),
    val accountCount: Int = 0,
)

class HomeVM(c: AppContainer) : ViewModel() {
    private val ledger = c.db.ledger()
    private val ref = c.db.ref()
    private val day = dayRange()

    private val money = combine(ref.currencies(), ledger.allAccountBalances(), ledger.allCashBalances()) { cur, bal, cash ->
        Triple(cur, bal, cash)
    }
    private val extra = combine(
        ledger.recent(8), ledger.sumByType("income", day.first, day.second),
        ledger.sumByType("expense", day.first, day.second), ref.accounts(),
    ) { r, inc, exp, acc -> listOf(r, inc, exp, acc) }

    @Suppress("UNCHECKED_CAST")
    val state: StateFlow<HomeState> = combine(money, extra) { (cur, bal, cash), x ->
        val codes = cur.map { it.code }
        HomeState(
            loaded = true,
            currencies = cur.associateBy { it.code },
            summaries = HomeSummary.build(codes, bal.map { HomeSummary.Bal(it.accountId, it.currencyCode, it.balance) },
                cash.associate { it.currencyCode to it.balance }),
            recent = x[0] as List<RecentRow>,
            todayIncome = (x[1] as List<CurrencyBalance>).associate { it.currencyCode to it.balance },
            todayExpense = (x[2] as List<CurrencyBalance>).associate { it.currencyCode to it.balance },
            accountCount = (x[3] as List<AccountEntity>).count { !it.archived },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeState())
}

// ---------------------------------------------------------------- الحسابات

class AccountsVM(private val c: AppContainer) : ViewModel() {
    private val ledger = c.db.ledger()
    private val ref = c.db.ref()
    val query = MutableStateFlow("")
    val sort = MutableStateFlow(AccountSort.NAME)
    val currency = MutableStateFlow("YER")
    val hideZero = MutableStateFlow(false)
    val showArchived = MutableStateFlow(false)

    val currencies: StateFlow<List<CurrencyEntity>> = ref.currencies().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val types: StateFlow<List<AccountTypeEntity>> = ref.accountTypes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val allRows = combine(ref.accounts(), ledger.allAccountBalances()) { accs, bals ->
        val by = bals.groupBy { it.accountId }
        accs.map { a ->
            val b = by[a.id].orEmpty()
            AccountRow(a.id, a.name, a.phone, a.createdAt, a.archived,
                b.associate { it.currencyCode to it.balance }, b.maxOfOrNull { it.lastAt })
        }
    }
    private val opts = combine(query, sort, currency, hideZero, showArchived) { q, s, c, h, a -> listOf(q, s, c, h, a) }

    val rows: StateFlow<List<AccountRow>> = combine(allRows, opts) { rows, o ->
        AccountListLogic.apply(rows, o[0] as String, o[1] as AccountSort, o[2] as String, o[3] as Boolean, o[4] as Boolean)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalCount: StateFlow<Int> = ref.accounts().combine(showArchived) { a, s -> a.count { s || !it.archived } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    fun archive(id: Long, archived: Boolean) = viewModelScope.launch {
        ref.account(id)?.let { ref.updateAccount(it.copy(archived = archived)) }
    }
}

// ---------------------------------------------------------------- تفاصيل حساب

data class DetailLine(val entry: LedgerEntryEntity, val balanceAfter: Long, val reversed: Boolean)

class AccountDetailVM(private val c: AppContainer, val accountId: Long) : ViewModel() {
    private val ledger = c.db.ledger()
    private val ref = c.db.ref()
    val account: StateFlow<AccountEntity?> = ref.accountFlow(accountId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val currencies: StateFlow<List<CurrencyEntity>> = ref.currencies().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** الأسطر الأحدث أولًا، والرصيد بعد كل عملية يأتي من Statement (نفس المنطق المركزي). */
    val lines: StateFlow<List<DetailLine>> = ledger.accountEntries(accountId).combine(ref.currencies()) { entries, _ ->
        val reversedUuids = entries.mapNotNull { it.reversalOfUuid }.toSet()
        val after = HashMap<Long, Long>()
        entries.groupBy { it.currencyCode }.forEach { (_, list) ->
            Statement.build(list.map { Statement.Input(it.id, it.occurredAt, TxType.fromCode(it.type), it.amountMinor, it.accountDelta) })
                .forEach { after[it.entryId] = it.balanceAfter }
        }
        entries.sortedWith(compareByDescending<LedgerEntryEntity> { it.occurredAt }.thenByDescending { it.id })
            .map { DetailLine(it, after[it.id] ?: 0, it.uuid in reversedUuids) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val balances: StateFlow<Map<String, Long>> = ledger.allAccountBalances()
        .combine(ref.currencies()) { b, _ -> b.filter { it.accountId == accountId }.associate { it.currencyCode to it.balance } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    suspend fun lockOf(e: LedgerEntryEntity) = c.repo.lockOf(e)
    suspend fun history(e: LedgerEntryEntity) = ref.auditFor(e.uuid)
    suspend fun trail(e: LedgerEntryEntity) = c.repo.correctionTrail(e)

    fun delete(e: LedgerEntryEntity, onError: (String) -> Unit) = viewModelScope.launch {
        try { c.repo.softDelete(e.id) } catch (x: LedgerException) { onError(x.message ?: "تعذر الحذف") }
    }
    fun reverse(e: LedgerEntryEntity, onError: (String) -> Unit) = viewModelScope.launch {
        try { c.repo.reverse(e.id, reason = "تصحيح") } catch (x: LedgerException) { onError(x.message ?: "تعذر العكس") }
    }
}

// ---------------------------------------------------------------- إضافة / تعديل / تصحيح

class AddVM(
    private val c: AppContainer, initialType: TxType, private val initialAccountId: Long?,
    private val editId: Long?, private val correctId: Long?,
) : ViewModel() {
    private val ref = c.db.ref()
    private val ledger = c.db.ledger()
    /** يُولَّد مرة واحدة لهذه الشاشة: أي ضغطة حفظ مكررة تُتجاهل في قاعدة البيانات. */
    private val requestUuid = UUID.randomUUID().toString()
    val mode get() = when { correctId != null -> "correct"; editId != null -> "edit"; else -> "new" }

    var type by mutableStateOf(initialType); private set
    var account by mutableStateOf<AccountEntity?>(null); private set
    var query by mutableStateOf(""); private set
    var suggestions by mutableStateOf<List<AccountEntity>>(emptyList()); private set
    var amountText by mutableStateOf(""); private set
    var currency by mutableStateOf(""); private set
    var dateMs by mutableStateOf(System.currentTimeMillis()); private set
    var details by mutableStateOf("")
    var notes by mutableStateOf("")
    var categoryId by mutableStateOf<Long?>(null)
    var currencies by mutableStateOf<List<CurrencyEntity>>(emptyList()); private set
    var categories by mutableStateOf<List<CategoryEntity>>(emptyList()); private set
    var balanceNow by mutableStateOf<Long?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    /** عملية تسبق تصفية الحساب: تنتظر موافقة المستخدم (التاريخ المطلوب، تاريخ التسوية). */
    var backdate by mutableStateOf<BackdatedException?>(null); private set
    fun dismissBackdate() { backdate = null }
    var saving by mutableStateOf(false); private set
    var done by mutableStateOf(false); private set
    var loaded by mutableStateOf(false); private set
    private var original: LedgerEntryEntity? = null

    val cur get() = currencies.firstOrNull { it.code == currency }

    init {
        viewModelScope.launch {
            c.ready.join()
            currencies = ref.currenciesNow()
            categories = ref.categories().first()
            currency = currencies.firstOrNull { it.isDefault }?.code ?: currencies.firstOrNull()?.code ?: ""
            val src = (editId ?: correctId)?.let { ledger.byId(it) }
            if (src != null) {
                original = src
                type = TxType.fromCode(src.type)
                currency = src.currencyCode
                amountText = MoneyFormat.format(src.amountMinor, currencies.firstOrNull { it.code == src.currencyCode }?.decimals ?: 0).replace(",", "")
                details = src.details.orEmpty(); notes = src.notes.orEmpty(); categoryId = src.categoryId
                if (mode == "edit") dateMs = src.occurredAt
                src.accountId?.let { account = ref.account(it) }
            } else initialAccountId?.let { id ->
                ref.account(id)?.let { a ->
                    account = a
                    a.defaultCurrency?.takeIf { d -> currencies.any { it.code == d } }?.let { currency = it }
                }
            }
            loaded = true
            refreshPreview()
        }
    }

    private fun refreshPreview() = viewModelScope.launch {
        val a = account
        balanceNow = if (a == null || currency.isEmpty()) null else {
            var b = ledger.accountBalance(a.id, currency)
            val o = original
            // في التعديل/التصحيح الأصل يُلغى أثره، فنعرض الرصيد كما سيصبح بعد استبداله
            if (o != null && o.accountId == a.id && o.currencyCode == currency) b -= o.accountDelta
            b
        }
    }

    /** الرصيد بعد العملية كما سيُسجَّل (معاينة)، أو null إن لم تكتمل البيانات. */
    fun previewAfter(): Long? {
        val base = balanceNow ?: return null
        val minor = MoneyFormat.parse(amountText, cur?.decimals ?: 0) ?: return base
        return try { base + LedgerRules.effect(type, minor, hasAccount = account != null).accountDelta } catch (e: LedgerException) { base }
    }

    fun onType(t: TxType) { type = t; refreshPreview() }
    fun onAmount(s: String) {
        amountText = s.filter { it.isDigit() || it == '.' || it == ',' || it == '٫' || it == '٬' }
        refreshPreview()
    }
    fun onCurrency(code: String) { currency = code; refreshPreview() }
    fun onDate(ms: Long) { dateMs = ms }
    fun onQuery(q: String) {
        query = q
        viewModelScope.launch { suggestions = if (q.isBlank()) emptyList() else ref.searchAccounts(q.trim()) }
    }
    fun pick(a: AccountEntity) {
        account = a; query = ""; suggestions = emptyList()
        a.defaultCurrency?.takeIf { d -> currencies.any { it.code == d } }?.let { currency = it }
        refreshPreview()
    }
    fun clearAccount() { account = null; refreshPreview() }

    fun quickCreate() = viewModelScope.launch {
        val (id, err) = createAccountFrom(c, query, "", null, currency, "", 1, currencies)
        if (err != null) error = err else id?.let { ref.account(it)?.let(::pick) }
    }

    fun save(confirmedBackdate: Boolean = false) {
        if (saving || done) return
        saving = true; error = null; backdate = null
        viewModelScope.launch {
            try {
                c.ready.join()
                val cu = cur ?: throw LedgerException("اختر العملة")
                val minor = MoneyFormat.parse(amountText, cu.decimals)
                    ?: throw LedgerException("أدخل مبلغًا صحيحًا أكبر من صفر")
                if (TxLabels.accountRequired(type) && account == null) throw LedgerException("اختر الحساب")
                val box = original?.cashBoxId ?: ref.mainCashBox()?.id
                val req = PostRequest(
                    uuid = requestUuid, type = type, accountId = account?.id, cashBoxId = box,
                    currencyCode = currency, amountMinor = minor, occurredAt = dateMs, categoryId = categoryId,
                    details = details.trim().ifEmpty { null }, notes = notes.trim().ifEmpty { null },
                    confirmBackdate = confirmedBackdate,
                )
                when (mode) {
                    "edit" -> c.repo.editInPlace(editId!!, req)
                    "correct" -> c.repo.correct(correctId!!, req, reason = notes.trim().ifEmpty { null })
                    else -> c.repo.post(req)
                }
                done = true
            } catch (e: BackdatedException) {
                backdate = e; saving = false
            } catch (e: LedgerException) {
                error = e.message; saving = false
            } catch (e: Exception) {
                error = "تعذر الحفظ: ${e.message}"; saving = false
            }
        }
    }
}
