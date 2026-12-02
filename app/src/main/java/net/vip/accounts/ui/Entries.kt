package net.vip.accounts.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.vip.accounts.AppContainer
import net.vip.accounts.data.*
import net.vip.accounts.domain.*
import java.util.UUID

class EntryOps(val c: AppContainer) {
    suspend fun load(id: Long) = c.db.ledger().byId(id)
    suspend fun lock(e: LedgerEntryEntity) = c.repo.lockOf(e)
    suspend fun history(e: LedgerEntryEntity) = c.db.ref().auditFor(e.uuid)
    suspend fun trail(e: LedgerEntryEntity) = c.repo.correctionTrail(e)
    suspend fun delete(e: LedgerEntryEntity): String? = try { c.repo.softDelete(e.id); null } catch (x: LedgerException) { x.message ?: "تعذر الحذف" }
    suspend fun reverse(e: LedgerEntryEntity): String? = try { c.repo.reverse(e.id, reason = "تصحيح"); null } catch (x: LedgerException) { x.message ?: "تعذر العكس" }
}

/** يحمّل القيد بمعرّفه ثم يعرض ورقة تفاصيله وإجراءاته. */
@Composable
fun EntrySheetHost(c: AppContainer, id: Long, curMap: Map<String, CurrencyEntity>, onClose: () -> Unit, onEdit: (Long) -> Unit, onCorrect: (Long) -> Unit) {
    val ops = remember { EntryOps(c) }
    val e by produceState<LedgerEntryEntity?>(null, id) { value = ops.load(id) }
    e?.let { en -> EntrySheet(ops, en, curMap[en.currencyCode], onClose, { onEdit(en.id) }, { onCorrect(en.id) }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntrySheet(ops: EntryOps, e: LedgerEntryEntity, cu: CurrencyEntity?, onClose: () -> Unit, onEdit: () -> Unit, onCorrect: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lock by produceState<Corrections.Lock?>(null, e) { value = ops.lock(e) }
    val history by produceState(emptyList<AuditEntity>(), e) { value = ops.history(e) }
    val trail by produceState(emptyList<LedgerRepository.TrailItem>(), e) { value = ops.trail(e) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val type = TxType.fromCode(e.type)
    val formType = type in TxLabels.addable

    ModalBottomSheet(onDismissRequest = onClose, containerColor = androidx.compose.ui.graphics.Color.White) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(TxLabels.label(type, e.reversalOfUuid != null), style = MaterialTheme.typography.titleLarge)
            Text(money(e.amountMinor, cu), style = MaterialTheme.typography.headlineMedium, color = if (e.accountDelta != 0L) sideColor(e.accountDelta) else Vip.Black)
            Text(fmtDateTime(e.occurredAt), color = Vip.GreyText)
            e.details?.let { Text(it) }
            e.notes?.let { Text("ملاحظات: $it", color = Vip.GreyText) }
            if (e.cashDelta != 0L) Text(if (e.cashDelta > 0) "دخل إلى الصندوق ${money(e.cashDelta, cu)}" else "خرج من الصندوق ${money(-e.cashDelta, cu)}", color = Vip.GreyText)
            e.actualOccurredAt?.let { Text("تاريخ الحدوث الفعلي: ${fmtDate(it)} (سُجِّلت كقيد تصحيحي بتاريخ ${fmtDate(e.occurredAt)})", color = Vip.Warning) }
            if (trail.isNotEmpty()) {
                SectionTitle("سجل التصحيح")
                trail.forEach { t ->
                    val role = when (t.role) { Corrections.Role.ORIGINAL -> "العملية الأصلية"; Corrections.Role.REVERSAL -> "القيد العكسي"; Corrections.Role.CORRECTED -> "القيد الصحيح" }
                    Text("$role — ${money(t.entry.amountMinor, cu)} — ${fmtDateTime(t.entry.occurredAt)}" + (t.entry.actualOccurredAt?.let { " (حدثت فعليًا ${fmtDate(it)})" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = if (t.entry.id == e.id) FontWeight.Bold else FontWeight.Normal)
                }
            }
            if (history.size > 1 || history.any { it.action != "create" }) {
                SectionTitle("سجل التعديلات")
                history.forEach { Text("${when (it.action) { "update" -> "تعديل"; "delete" -> "حذف"; "reverse" -> "عكس"; else -> "إنشاء" }} — ${fmtDateTime(it.at)}", color = Vip.GreyText, style = MaterialTheme.typography.bodyMedium) }
            }
            Spacer(Modifier.height(8.dp))
            val l = lock
            if (l == null) CircularProgressIndicator(color = Vip.Red) else {
                if (l == Corrections.Lock.SETTLED_AFTER)
                    Text("هذه العملية قبل تصفية حساب لاحقة، لذلك لا تُعدَّل في مكانها. استخدم «عكس وتصحيح» لتسجيل قيد عكسي ثم القيد الصحيح.", color = Vip.Warning)
                if (Corrections.canEditInPlace(l) && formType) GhostButton("تعديل", Modifier.fillMaxWidth(), onEdit)
                if (Corrections.canReverse(l) && formType && l != Corrections.Lock.IS_TRANSFER && l != Corrections.Lock.IS_SETTLEMENT)
                    Button(onCorrect, Modifier.fillMaxWidth()) { Text("عكس وتصحيح") }
                if (Corrections.canReverse(l)) GhostButton("عكس فقط", Modifier.fillMaxWidth()) { confirm = "reverse" }
                if (Corrections.canEditInPlace(l) || l == Corrections.Lock.IS_TRANSFER) TextButton({ confirm = "delete" }, Modifier.fillMaxWidth()) { Text("حذف", color = Vip.Negative) }
                if (l == Corrections.Lock.IS_REVERSAL || l == Corrections.Lock.ALREADY_REVERSED) Text("لا يمكن تغيير هذا القيد.", color = Vip.GreyText)
            }
        }
    }
    confirm?.let { what ->
        val isDelete = what == "delete"
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(if (isDelete) "حذف العملية؟" else "عكس العملية؟") },
            text = { Text(if (isDelete) "سيتغير الرصيد بعد الحذف. تبقى العملية في سجل التدقيق." else "سيُسجَّل قيد عكسي بتاريخ اليوم يلغي أثرها، وتبقى العملية الأصلية ظاهرة.") },
            confirmButton = { Button({ confirm = null; onClose(); scope.launch { (if (isDelete) ops.delete(e) else ops.reverse(e))?.let { toast(ctx, it) } } }) { Text(if (isDelete) "حذف" else "عكس") } },
            dismissButton = { TextButton({ confirm = null }) { Text("إلغاء", color = Vip.Black) } })
    }
}

/** كل الصفوف + العملات، مشتركة بين شاشات القوائم والتقارير. */
@Composable
fun rememberLedger(c: AppContainer): Triple<List<Row>, List<CurrencyEntity>, Fmt> {
    val rows by remember { c.db.ledger().flatRows().map { l -> l.map(FlatRow::toRow) } }.collectAsStateWithLifecycle(emptyList())
    val cur by remember { c.db.ref().allCurrencies() }.collectAsStateWithLifecycle(emptyList())
    return Triple(rows, cur, remember(cur) { fmtOf(cur) })
}

// ------------------------------------------------------------------ العمليات (قائمة كل الحركات + بحث شامل)

@Composable
fun EntriesScreen(c: AppContainer, padding: PaddingValues, onEdit: (Long) -> Unit, onCorrect: (Long) -> Unit) {
    val (rows, currencies, _) = rememberLedger(c)
    val curMap = currencies.associateBy { it.code }
    var q by remember { mutableStateOf("") }
    var cur by remember { mutableStateOf<String?>(null) }
    var kind by remember { mutableStateOf<Set<TxType>>(emptySet()) }
    var open by remember { mutableStateOf<Long?>(null) }
    val kinds = listOf("الكل" to emptySet<TxType>(), "مبيعات" to setOf(TxType.SALE_CASH, TxType.SALE_CREDIT), "مديونية" to setOf(TxType.OWED_TO_HIM, TxType.OWED_BY_HIM), "استلمنا/دفعنا" to setOf(TxType.RECEIPT, TxType.PAYMENT),
        "إيراد/مصروف" to setOf(TxType.INCOME, TxType.EXPENSE), "تصفية حساب" to setOf(TxType.SETTLEMENT), "تحويلات" to setOf(TxType.TRANSFER_IN, TxType.TRANSFER_OUT, TxType.CASH_TRANSFER_IN, TxType.CASH_TRANSFER_OUT))
    val shown = remember(rows, q, cur, kind) { Reports.sort(Reports.filter(rows, Filter(query = q, currency = cur, types = kind)), SortKey.DATE) }

    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        Text("العمليات", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(16.dp, 8.dp), singleLine = true,
            placeholder = { Text("بحث: اسم، هاتف، مبلغ، تفاصيل، تصنيف، تاريخ 25-05-2026") }, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            kinds.forEach { (l, s) -> FilterChip(kind == s, { kind = s }, { Text(l) }) }
        }
        Box(Modifier.padding(16.dp, 4.dp)) { CurrencyChips(currencies, cur, allowAll = true) { cur = it } }
        if (rows.isEmpty()) EmptyState("لا توجد عمليات حتى الآن، اضغط + لإضافة أول عملية", Modifier.weight(1f))
        else if (shown.isEmpty()) EmptyState("لا توجد نتائج مطابقة", Modifier.weight(1f))
        else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 96.dp)) {
            items(shown, key = { it.id }) { r -> RowItem(r, curMap[r.currency]) { open = r.id } }
        }
    }
    open?.let { id -> EntrySheetHost(c, id, curMap, { open = null }, { open = null; onEdit(it) }, { open = null; onCorrect(it) }) }
}

// ------------------------------------------------------------------ الإيرادات والمصروفات

@Composable
fun IncomeExpenseScreen(c: AppContainer, onBack: () -> Unit, onAdd: (TxType) -> Unit, onEdit: (Long) -> Unit, onCorrect: (Long) -> Unit) {
    val (rows, currencies, fmt) = rememberLedger(c)
    val curMap = currencies.associateBy { it.code }
    val cats by remember { c.db.ref().allCategories() }.collectAsStateWithLifecycle(emptyList())
    var tab by remember { mutableStateOf(TxType.INCOME) }
    var q by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf<Long?>(null) }
    var open by remember { mutableStateOf<Long?>(null) }
    val list = remember(rows, tab, q, cat) { Reports.sort(Reports.filter(rows, Filter(types = setOf(tab), query = q, categoryId = cat)), SortKey.DATE) }
    val totals = Reports.periodSummary(list)

    Scaffold(topBar = { SubTopBar("الإيرادات والمصروفات", onBack) }, containerColor = androidx.compose.ui.graphics.Color.White,
        bottomBar = { Box(Modifier.navigationBarsPadding().padding(16.dp)) { PrimaryButton(if (tab == TxType.INCOME) "+ تسجيل إيراد" else "+ تسجيل مصروف") { onAdd(tab) } } }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(tab == TxType.INCOME, { tab = TxType.INCOME; cat = null }, { Text("الإيرادات") })
                FilterChip(tab == TxType.EXPENSE, { tab = TxType.EXPENSE; cat = null }, { Text("المصروفات") })
            }
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(16.dp, 8.dp), singleLine = true, placeholder = { Text("بحث") })
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cats.filter { it.kind == (if (tab == TxType.INCOME) "income" else "expense") && !it.archived }.forEach { ct -> FilterChip(cat == ct.id, { cat = if (cat == ct.id) null else ct.id }, { Text(ct.name) }) }
            }
            if (totals.isNotEmpty()) SoftCard(Modifier.padding(16.dp)) {
                totals.forEach { Text("الإجمالي ${it.currency}: " + fmt.money(if (tab == TxType.INCOME) it.income else it.expense, it.currency), fontWeight = FontWeight.Bold) }
            }
            if (list.isEmpty()) EmptyState(if (tab == TxType.INCOME) "لا توجد إيرادات مسجلة" else "لا توجد مصروفات مسجلة")
            else LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp)) { items(list, key = { it.id }) { r -> RowItem(r, curMap[r.currency]) { open = r.id } } }
        }
    }
    open?.let { id -> EntrySheetHost(c, id, curMap, { open = null }, { open = null; onEdit(it) }, { open = null; onCorrect(it) }) }
}

// ------------------------------------------------------------------ الصندوق

@Composable
fun CashScreen(c: AppContainer, onBack: () -> Unit, onEdit: (Long) -> Unit, onCorrect: (Long) -> Unit) {
    val (rows, currencies, _) = rememberLedger(c)
    val curMap = currencies.associateBy { it.code }
    val boxes by remember { c.db.ref().allCashBoxes() }.collectAsStateWithLifecycle(emptyList())
    var boxFilter by remember { mutableStateOf<Long?>(null) }
    var dlg by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<Long?>(null) }
    val cash = rows.filter { it.cashBoxId != null && it.cashDelta != 0L }
    val shown = cash.filter { boxFilter == null || it.cashBoxId == boxFilter }.sortedWith(compareByDescending<Row> { it.at }.thenByDescending { it.id }).take(200)

    Scaffold(topBar = { SubTopBar("الصندوق", onBack) }, containerColor = androidx.compose.ui.graphics.Color.White) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            items(boxes.filter { !it.archived }, key = { it.id }) { b ->
                val bal = cash.filter { it.cashBoxId == b.id }.groupBy { it.currency }.mapValues { it.value.sumOf { r -> r.cashDelta } }
                SoftCard(Modifier.padding(bottom = 10.dp).clickable { boxFilter = if (boxFilter == b.id) null else b.id }) {
                    Text(b.name + if (boxFilter == b.id) "  (محدد)" else "", style = MaterialTheme.typography.titleMedium)
                    if (bal.isEmpty()) Text("الرصيد: 0", color = Vip.GreyText)
                    bal.forEach { (cur, v) -> Text(money(v, curMap[cur]), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = if (v < 0) Vip.Negative else Vip.Black) }
                }
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ dlg = "deposit" }) { Text("إيداع") }
                    Button({ dlg = "withdraw" }) { Text("سحب") }
                    if (boxes.size > 1) GhostButton("تحويل بين صندوقين") { dlg = "transfer" }
                    GhostButton("صندوق جديد") { dlg = "new" }
                }
                SectionTitle("سجل حركات الصندوق")
                if (shown.isEmpty()) EmptyState("لا توجد حركات في الصندوق بعد")
            }
            items(shown, key = { it.id }) { r -> RowItem(r, curMap[r.currency]) { open = r.id } }
        }
    }
    when (dlg) {
        "deposit", "withdraw" -> CashOpDialog(c, boxes.filter { !it.archived }, currencies, deposit = dlg == "deposit") { dlg = null }
        "transfer" -> CashTransferDialog(c, boxes.filter { !it.archived }, currencies) { dlg = null }
        "new" -> NewBoxDialog(c, currencies) { dlg = null }
    }
    open?.let { id -> EntrySheetHost(c, id, curMap, { open = null }, { open = null; onEdit(it) }, { open = null; onCorrect(it) }) }
}

@Composable
private fun CashOpDialog(c: AppContainer, boxes: List<CashBoxEntity>, currencies: List<CurrencyEntity>, deposit: Boolean, onDismiss: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val uuid = remember { UUID.randomUUID().toString() }
    var box by remember { mutableStateOf(boxes.firstOrNull()?.id) }
    var cur by remember { mutableStateOf(currencies.firstOrNull { it.isDefault }?.code ?: currencies.firstOrNull()?.code) }
    var amount by remember { mutableStateOf("") }; var details by remember { mutableStateOf("") }; var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (deposit) "إيداع في الصندوق" else "سحب من الصندوق") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { boxes.forEach { b -> FilterChip(box == b.id, { box = b.id }, { Text(b.name) }) } }
            OutlinedTextField(amount, { amount = it }, label = { Text("المبلغ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            CurrencyChips(currencies, cur) { cur = it }
            OutlinedTextField(details, { details = it }, label = { Text("التفاصيل") })
            Text("الإيداع والسحب لا يُحتسبان إيرادًا ولا مصروفًا. للإيراد والمصروف استخدم قسمهما.", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
            err?.let { Text(it, color = Vip.Negative) }
        }
    }, confirmButton = {
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try {
                    val cu = currencies.first { it.code == cur }
                    val m = MoneyFormat.parse(amount, cu.decimals) ?: throw LedgerException("أدخل مبلغًا صحيحًا")
                    c.repo.post(PostRequest(uuid = uuid, type = if (deposit) TxType.CASH_DEPOSIT else TxType.CASH_WITHDRAW, cashBoxId = box, currencyCode = cu.code,
                        amountMinor = m, occurredAt = System.currentTimeMillis(), details = details.ifBlank { null }))
                    toast(ctx, "تم الحفظ بنجاح"); onDismiss()
                } catch (e: LedgerException) { err = e.message; busy = false } catch (e: Exception) { err = "تعذر الحفظ"; busy = false }
            }
        }) { Text("حفظ") }
    }, dismissButton = { TextButton(onDismiss) { Text("إلغاء", color = Vip.Black) } })
}

@Composable
private fun CashTransferDialog(c: AppContainer, boxes: List<CashBoxEntity>, currencies: List<CurrencyEntity>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val uuid = remember { UUID.randomUUID().toString() }
    var from by remember { mutableStateOf(boxes.firstOrNull()?.id) }; var to by remember { mutableStateOf(boxes.getOrNull(1)?.id) }
    var cur by remember { mutableStateOf(currencies.firstOrNull { it.isDefault }?.code ?: currencies.firstOrNull()?.code) }
    var amount by remember { mutableStateOf("") }; var err by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("تحويل بين صندوقين") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("من", color = Vip.GreyText); Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { boxes.forEach { b -> FilterChip(from == b.id, { from = b.id }, { Text(b.name) }) } }
            Text("إلى", color = Vip.GreyText); Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { boxes.forEach { b -> FilterChip(to == b.id, { to = b.id }, { Text(b.name) }) } }
            OutlinedTextField(amount, { amount = it }, label = { Text("المبلغ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            CurrencyChips(currencies, cur) { cur = it }
            err?.let { Text(it, color = Vip.Negative) }
        }
    }, confirmButton = {
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try {
                    val cu = currencies.first { it.code == cur }
                    val m = MoneyFormat.parse(amount, cu.decimals) ?: throw LedgerException("أدخل مبلغًا صحيحًا")
                    c.repo.cashTransfer(uuid, from ?: 0, to ?: 0, cu.code, m, System.currentTimeMillis(), null); toast(ctx, "تم التحويل"); onDismiss()
                } catch (e: LedgerException) { err = e.message; busy = false } catch (e: Exception) { err = "تعذر الحفظ"; busy = false }
            }
        }) { Text("تحويل") }
    }, dismissButton = { TextButton(onDismiss) { Text("إلغاء", color = Vip.Black) } })
}

@Composable
private fun NewBoxDialog(c: AppContainer, currencies: List<CurrencyEntity>, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }; var opening by remember { mutableStateOf("") }
    var cur by remember { mutableStateOf(currencies.firstOrNull { it.isDefault }?.code) }; var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("صندوق جديد") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("اسم الصندوق") }, singleLine = true)
            OutlinedTextField(opening, { opening = it }, label = { Text("رصيد افتتاحي (اختياري)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            if (opening.isNotBlank()) CurrencyChips(currencies, cur) { cur = it }
            err?.let { Text(it, color = Vip.Negative) }
        }
    }, confirmButton = {
        Button({
            scope.launch {
                try {
                    val m = if (opening.isBlank()) 0L else MoneyFormat.parse(opening, currencies.first { it.code == cur }.decimals) ?: throw LedgerException("رصيد غير صحيح")
                    c.ready.join(); c.repo.createCashBox(name, m, cur); onDismiss()
                } catch (e: LedgerException) { err = e.message }
            }
        }) { Text("حفظ") }
    }, dismissButton = { TextButton(onDismiss) { Text("إلغاء", color = Vip.Black) } })
}
