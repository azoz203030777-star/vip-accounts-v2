package net.vip.accounts.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.vip.accounts.AppContainer
import net.vip.accounts.data.AccountEntity
import net.vip.accounts.domain.*

@Composable
fun ReportsScreen(c: AppContainer, padding: PaddingValues, initialKind: ReportKind, initialAccount: Long?) {
    val (rows, currencies, fmt) = rememberLedger(c)
    val boxes by remember { c.db.ref().allCashBoxes() }.collectAsStateWithLifecycle(emptyList())
    val types by remember { c.db.ref().allAccountTypes() }.collectAsStateWithLifecycle(emptyList())
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(initialKind) }
    var preset by remember { mutableStateOf(Preset.MONTH) }
    var from by remember { mutableStateOf<Long?>(null) }
    var to by remember { mutableStateOf<Long?>(null) }
    var cur by remember { mutableStateOf<String?>(null) }
    var q by remember { mutableStateOf("") }
    var typeName by remember { mutableStateOf<String?>(null) }
    var box by remember { mutableStateOf<Long?>(null) }
    var account by remember { mutableStateOf<AccountEntity?>(null) }
    var pick by remember { mutableStateOf<String?>(null) }
    var showFilters by remember { mutableStateOf(false) }
    LaunchedEffect(initialAccount) { initialAccount?.let { account = c.db.ref().account(it) } }

    val (pf, pt) = if (preset == Preset.CUSTOM) from to to else Periods.range(preset, System.currentTimeMillis())
    val noPeriod = kind in setOf(ReportKind.TOTALS, ReportKind.ACCOUNTS)
    val filter = Filter(from = pf, to = pt, accountId = account?.id, accountTypeName = typeName, currency = cur, query = q, cashBoxId = box)
    val table = remember(kind, rows, filter, fmt, boxes) {
        ReportTables.build(kind, rows, filter, fmt, account?.name, { id -> boxes.firstOrNull { it.id == id }?.name ?: "" })
    }

    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        Text("التقارير", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportKind.entries.forEach { k -> FilterChip(kind == k, { kind = k }, { Text(k.ar) }) }
        }
        if (!noPeriod) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Preset.entries.forEach { p -> FilterChip(preset == p, { preset = p; if (p == Preset.CUSTOM) pick = "from" }, { Text(p.ar) }) }
        }
        if (preset == Preset.CUSTOM && !noPeriod) Row(Modifier.padding(16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("من: " + (from?.let(::fmtDate) ?: "—")) { pick = "from" }
            GhostButton("إلى: " + (to?.let(::fmtDate) ?: "—")) { pick = "to" }
        }
        Box(Modifier.padding(16.dp, 8.dp)) { CurrencyChips(currencies, cur, allowAll = true) { cur = it } }
        if (kind == ReportKind.STATEMENT) Box(Modifier.padding(horizontal = 16.dp)) { AccountField(c, account, "الحساب") { account = it } }
        TextButton({ showFilters = !showFilters }) { Text(if (showFilters) "إخفاء الفلاتر" else "فلاتر إضافية", color = Vip.Black) }
        if (showFilters) Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("بحث") })
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(typeName == null, { typeName = null }, { Text("كل الأنواع") })
                types.forEach { t -> FilterChip(typeName == t.name, { typeName = t.name }, { Text(t.name) }) }
            }
            if (kind == ReportKind.CASH && boxes.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(box == null, { box = null }, { Text("كل الصناديق") })
                boxes.forEach { b -> FilterChip(box == b.id, { box = b.id }, { Text(b.name) }) }
            }
        }
        Row(Modifier.padding(16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ scope.launch { try { Exporter.pdf(ctx, table) } catch (e: Exception) { toast(ctx, "تعذر إنشاء PDF") } } }) { Text("PDF / مشاركة") }
            GhostButton("CSV") { scope.launch { try { Exporter.csv(ctx, table) } catch (e: Exception) { toast(ctx, "تعذر إنشاء CSV") } } }
        }
        Text(table.title + " — " + table.subtitle, Modifier.padding(horizontal = 16.dp), color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
        if (table.rows.isEmpty()) EmptyState("لا توجد بيانات لهذا التقرير في الفترة المحددة", Modifier.weight(1f))
        else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, padding.calculateBottomPadding() + 24.dp)) {
            items(table.rows.size) { i ->
                val r = table.rows[i]
                SoftCard(Modifier.padding(bottom = 8.dp)) {
                    r.forEachIndexed { j, v -> if (v.isNotBlank()) Row { Text(table.headers.getOrElse(j) { "" } + ": ", color = Vip.GreyText, style = MaterialTheme.typography.bodyMedium); Text(v, fontWeight = if (j == r.lastIndex) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.bodyMedium) } }
                }
            }
            if (table.summary.isNotEmpty()) item {
                SoftCard { table.summary.forEach { (k, v) -> Text("$k: $v", fontWeight = FontWeight.Bold) } }
            }
        }
    }
    pick?.let { which ->
        DatePickDialog(System.currentTimeMillis(), { pick = null }) { u ->
            val d = pickedToLocalDayStart(u)
            if (which == "from") from = d else to = Periods.dayEnd(d)
            if (which == "from" && to == null) pick = "to" else pick = null
        }
    }
}
