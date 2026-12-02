package net.vip.accounts.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import net.vip.accounts.AppContainer
import net.vip.accounts.R
import net.vip.accounts.data.RecentRow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.Brush
import net.vip.accounts.domain.*
import net.vip.accounts.domain.TxLabels
import net.vip.accounts.domain.TxType

@Composable
fun HomeScreen(
    c: AppContainer, padding: PaddingValues,
    onAdd: (TxType) -> Unit, onOpenAccount: (Long) -> Unit, onAccounts: () -> Unit,
    onReport: (ReportKind) -> Unit = {}, onCash: () -> Unit = {}, onOldDebt: () -> Unit = {},
) {
    val (rows, currencies, _) = rememberLedger(c)
    val curMap = currencies.associateBy { it.code }
    var showAddAccount by remember { mutableStateOf(false) }
    var preset by remember { mutableStateOf(Preset.TODAY) }
    var from by remember { mutableStateOf<Long?>(null) }
    var to by remember { mutableStateOf<Long?>(null) }
    var pick by remember { mutableStateOf<String?>(null) }
    val now = System.currentTimeMillis()
    val (pf, pt) = if (preset == Preset.CUSTOM) from to to else Periods.range(preset, now)
    val period = remember(rows, pf, pt) { Reports.filter(rows, Filter(from = pf, to = pt)) }
    val codes = remember(rows, currencies) { currencies.map { it.code }.filter { code -> rows.any { it.currency == code } } }
    val stats = remember(rows, period, codes) { Dashboard.build(rows, period, codes) }
    val recent = remember(rows) { rows.sortedWith(compareByDescending<Row> { it.at }.thenByDescending { it.id }).take(8) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.White, Vip.Grey)))) {
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 96.dp),
    ) {
        item { Image(painterResource(R.drawable.vip_logo), null, Modifier.fillMaxWidth().height(84.dp), contentScale = ContentScale.Fit) }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Preset.TODAY, Preset.WEEK, Preset.MONTH, Preset.CUSTOM, Preset.ALL).forEach { p ->
                    FilterChip(preset == p, { preset = p; if (p == Preset.CUSTOM) pick = "from" }, { Text(if (p == Preset.CUSTOM && from != null) fmtDate(from!!) + " ← " + (to?.let(::fmtDate) ?: "...") else p.ar) })
                }
            }
        }
        if (rows.isEmpty()) item { EmptyState("لا توجد عمليات حتى الآن.\nاضغط «بيع كروت نقدًا» أو «بيع كروت آجل» لتسجيل أول عملية.") }
        items(stats, key = { it.currency }) { st ->
            AnimatedVisibility(shown, enter = fadeIn(tween(350)) + slideInVertically(tween(350)) { it / 8 }) { Dashboard8(st, curMap[st.currency], onReport, onCash, onOldDebt) }
        }
        if (stats.isNotEmpty()) item {
            Text("لا نعرض صافي ربح لأن تكلفة شراء الكروت غير مسجلة في التطبيق.", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
        }

        item { SectionTitle("إجراءات سريعة") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    VipButton("بيع كروت نقدًا", { onAdd(TxType.SALE_CASH) }, Modifier.weight(1f))
                    VipButton("بيع كروت آجل", { onAdd(TxType.SALE_CREDIT) }, Modifier.weight(1f), dark = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    VipButton("استلمنا منه", { onAdd(TxType.RECEIPT) }, Modifier.weight(1f), dark = true, glow = false)
                    VipButton("خرج من الصندوق", { onAdd(TxType.EXPENSE) }, Modifier.weight(1f), dark = true, glow = false)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("دفعنا له", Modifier.weight(1f)) { onAdd(TxType.PAYMENT) }
                    GhostButton("إضافة عميل", Modifier.weight(1f)) { showAddAccount = true }
                    GhostButton("العملاء", Modifier.weight(1f), onAccounts)
                }
            }
        }

        item { SectionTitle("آخر العمليات") }
        if (recent.isEmpty()) item { EmptyState("لا توجد عمليات حتى الآن") }
        items(recent, key = { it.id }) { r ->
            RowItem(r, curMap[r.currency]) { r.accountId?.let(onOpenAccount) }
            HorizontalDivider(color = Vip.GreyLine)
        }
    }
    }
    pick?.let { which ->
        DatePickDialog(now, { pick = null }) { u ->
            val d = pickedToLocalDayStart(u)
            if (which == "from") { from = d; to = Periods.dayEnd(d); pick = "to" } else { to = Periods.dayEnd(d); pick = null }
        }
    }
    if (showAddAccount) AddAccountDialog(c, onDismiss = { showAddAccount = false }, onCreated = { showAddAccount = false; onOpenAccount(it) })
}

@Composable
private fun Dashboard8(st: DashboardStats, cur: net.vip.accounts.data.CurrencyEntity?, onReport: (ReportKind) -> Unit, onCash: () -> Unit, onOldDebt: () -> Unit) {
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(cur?.name ?: st.currency, color = Vip.GreyText, style = MaterialTheme.typography.titleMedium)
        Metric("📈", "إجمالي المبيعات", money(st.salesTotal, cur), Vip.Black, big = true, glow = true) { onReport(ReportKind.SALES) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Metric("💵", "المبيعات النقدية", money(st.salesCash, cur), Vip.Black, Modifier.weight(1f)) { onReport(ReportKind.SALES) }
            Metric("🧾", "المبيعات الآجلة", money(st.salesCredit, cur), Vip.Black, Modifier.weight(1f)) { onReport(ReportKind.SALES) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Metric("✅", "المحصّل (استلمنا منهم)", money(st.collected, cur), Vip.Positive, Modifier.weight(1f)) { onReport(ReportKind.DETAILS) }
            Metric("⏳", "المتبقي على العملاء", money(st.remainingOnCustomers, cur), Vip.Positive, Modifier.weight(1f)) { onReport(ReportKind.ACCOUNTS) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Metric("📤", "إجمالي المصروفات", money(st.expenses, cur), Vip.Negative, Modifier.weight(1f)) { onReport(ReportKind.EXPENSES) }
            Metric("🏦", "الدين القديم المتبقي علينا", money(st.oldDebtRemaining, cur), Vip.Negative, Modifier.weight(1f), onClick = onOldDebt)
        }
        Metric("🗄️", "رصيد الصندوق", money(st.cash, cur), if (st.cash < 0) Vip.Negative else Vip.Black, big = true, glow = true, onClick = onCash)
    }
}

@Composable
private fun Metric(glyph: String, label: String, value: String, color: Color, modifier: Modifier = Modifier, big: Boolean = false, glow: Boolean = false, onClick: () -> Unit) {
    RaisedCard(modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon3D(glyph, sizeDp = if (big) 52.dp else 40.dp, glow = glow)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(label, color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
                Text(value, color = color, fontWeight = FontWeight.Bold, style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color) {
    Column {
        Text(label, color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
        Text(value, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun RecentItem(r: RecentRow, cur: net.vip.accounts.data.CurrencyEntity?, onClick: () -> Unit) {
    val type = TxType.fromCode(r.type)
    val delta = if (r.accountName != null) r.accountDelta else r.cashDelta
    // الاتجاه: ▲ أخضر عند نقص رصيد الحساب (دين لنا) أو دخول نقد لعملية بلا حساب
    val up = if (r.accountName != null) delta < 0 else delta > 0
    val col = if (delta == 0L) Vip.GreyText else if (up) Vip.Positive else Vip.Negative
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (delta == 0L) "●" else if (up) "▲" else "▼", color = col, modifier = Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text(r.accountName ?: TxLabels.label(type, r.reversalOfUuid != null), fontWeight = FontWeight.SemiBold)
            Text(
                buildString {
                    if (r.accountName != null) append(TxLabels.label(type, r.reversalOfUuid != null)).append(" · ")
                    append(fmtDate(r.occurredAt)); r.details?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                },
                color = Vip.GreyText, style = MaterialTheme.typography.labelMedium, maxLines = 1,
            )
        }
        Text(money(r.amountMinor, cur), color = col, fontWeight = FontWeight.Bold)
    }
}
