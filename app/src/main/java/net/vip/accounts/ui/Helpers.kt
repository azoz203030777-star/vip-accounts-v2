package net.vip.accounts.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.vip.accounts.AppContainer
import net.vip.accounts.data.AccountEntity
import net.vip.accounts.data.CurrencyEntity
import net.vip.accounts.data.ReportPdf
import net.vip.accounts.data.Share
import net.vip.accounts.domain.*
import java.io.File
import java.util.Calendar
import java.util.TimeZone

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()

fun fmtOf(currencies: List<CurrencyEntity>) =
    Fmt(currencies.associate { it.code to it.decimals }, currencies.associate { it.code to it.symbol })

private fun safeName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n]"), "_").take(60)

object Exporter {
    suspend fun pdf(ctx: Context, t: ReportTable) {
        val f = withContext(Dispatchers.Default) { ReportPdf.write(ctx, t, "شبكة إستراحة VIP", File(Share.exportsDir(ctx), safeName(t.title) + ".pdf")) }
        Share.send(ctx, f, "application/pdf", t.title)
    }
    suspend fun csv(ctx: Context, t: ReportTable) {
        val f = withContext(Dispatchers.IO) {
            File(Share.exportsDir(ctx), safeName(t.title) + ".csv").also { it.writeText(Csv.build(t.headers, t.rows + t.summary.map { (k, v) -> listOf(k, v) + List((t.headers.size - 2).coerceAtLeast(0)) { "" } })) }
        }
        Share.send(ctx, f, "text/csv", t.title)
    }
}

/** سطر عملية موحّد (من Row) للقوائم العامة. */
@Composable
fun RowItem(r: Row, cu: CurrencyEntity?, onClick: () -> Unit) {
    val delta = if (r.accountId != null) r.accountDelta else r.cashDelta
    val up = if (r.accountId != null) delta < 0 else delta > 0
    val col = if (delta == 0L) Vip.GreyText else if (up) Vip.Positive else Vip.Negative
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (delta == 0L) "●" else if (up) "▲" else "▼", color = col, modifier = Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text(r.accountName ?: r.counterparty ?: TxLabels.label(r.type, r.isReversal), fontWeight = FontWeight.SemiBold)
            Text(listOfNotNull(TxLabels.label(r.type, r.isReversal), fmtDate(r.at), r.categoryName, r.details?.takeIf { it.isNotBlank() }).joinToString(" · "),
                color = Vip.GreyText, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
        Text(money(r.amount, cu), color = col, fontWeight = FontWeight.Bold)
    }
    HorizontalDivider(color = Vip.GreyLine)
}

/** حقل اختيار حساب مع بحث أثناء الكتابة. */
@Composable
fun AccountField(c: AppContainer, selected: AccountEntity?, label: String, onSelect: (AccountEntity?) -> Unit) {
    var q by remember { mutableStateOf("") }
    var sug by remember { mutableStateOf<List<AccountEntity>>(emptyList()) }
    LaunchedEffect(q) { sug = if (q.isBlank()) emptyList() else { c.ready.join(); c.db.ref().searchAccounts(q.trim()) } }
    if (selected != null) {
        SoftCard(Modifier.clickable { onSelect(null) }) {
            Text(label, color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
            Text(selected.name, fontWeight = FontWeight.Bold)
            Text("اضغط للتغيير", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
        }
    } else Column {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) }, shape = RoundedCornerShape(14.dp))
        sug.forEach { a ->
            Text(a.name + (a.phone?.let { "  ·  $it" } ?: ""), Modifier.fillMaxWidth().clickable { onSelect(a); q = "" }.padding(12.dp))
            HorizontalDivider(color = Vip.GreyLine)
        }
    }
}

/** أزرار اختيار عملة أفقية. */
@Composable
fun CurrencyChips(currencies: List<CurrencyEntity>, selected: String?, allowAll: Boolean = false, onSelect: (String?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (allowAll) FilterChip(selected == null, { onSelect(null) }, { Text("كل العملات") })
        currencies.forEach { cu -> FilterChip(selected == cu.code, { onSelect(cu.code) }, { Text(cu.name) }) }
    }
}

/** منتقي تاريخ: يرجع بداية اليوم محليًا (للفلاتر) أو الوقت الحالي مدمجًا (للعمليات). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickDialog(initialMs: Long, onDismiss: () -> Unit, onPick: (utcMidnight: Long) -> Unit) {
    val st = rememberDatePickerState(initialSelectedDateMillis = initialMs)
    DatePickerDialog(onDismissRequest = onDismiss,
        confirmButton = { TextButton({ st.selectedDateMillis?.let(onPick); onDismiss() }) { Text("تم") } },
        dismissButton = { TextButton(onDismiss) { Text("إلغاء", color = Vip.Black) } }) { DatePicker(st) }
}

/** تحويل نتيجة المنتقي (UTC منتصف الليل) إلى بداية اليوم المحلي. */
fun pickedToLocalDayStart(utcMidnight: Long): Long {
    val u = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMidnight }
    return Calendar.getInstance().apply { clear(); set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH), 0, 0, 0) }.timeInMillis
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    VipButton(text, onClick, modifier.fillMaxWidth(), enabled)

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    OutlinedButton(onClick, modifier, colors = ButtonDefaults.outlinedButtonColors(contentColor = Vip.Black), shape = RoundedCornerShape(12.dp)) { Text(text) }

/** صف عنوان شاشة فرعية مع زر رجوع. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubTopBar(title: String, onBack: () -> Unit) = TopAppBar(
    title = { Text(title) },
    navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } },
    colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.White),
)
