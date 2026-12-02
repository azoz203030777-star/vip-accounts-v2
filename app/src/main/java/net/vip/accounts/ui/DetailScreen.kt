package net.vip.accounts.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import net.vip.accounts.AppContainer
import net.vip.accounts.data.LedgerEntryEntity
import net.vip.accounts.domain.Corrections
import net.vip.accounts.domain.CustomerSummary
import net.vip.accounts.domain.TxLabels
import net.vip.accounts.domain.TxType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountDetailScreen(
    c: AppContainer, accountId: Long, onBack: () -> Unit,
    onAdd: (Long) -> Unit, onStatement: (Long) -> Unit, onEdit: (Long) -> Unit, onCorrect: (Long) -> Unit,
) {
    val vm: AccountDetailVM = viewModel(key = "detail$accountId", factory = vmFactory { AccountDetailVM(c, accountId) })
    val account by vm.account.collectAsStateWithLifecycle()
    val lines by vm.lines.collectAsStateWithLifecycle()
    val balances by vm.balances.collectAsStateWithLifecycle()
    val currencies by vm.currencies.collectAsStateWithLifecycle()
    val curMap = currencies.associateBy { it.code }
    val ctx = LocalContext.current
    var selected by remember { mutableStateOf<LedgerEntryEntity?>(null) }
    var query by remember { mutableStateOf("") }
    var dlg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(account?.name ?: "") },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.White),
            )
        },
        bottomBar = {
            VipButton("+ إضافة عملية", { onAdd(accountId) }, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp))
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item {
                SoftCard {
                    Text("الرصيد الحالي", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
                    val nz = balances.filter { it.value != 0L }
                    if (nz.isEmpty()) Text("مسوّى (صفر)", style = MaterialTheme.typography.headlineMedium, color = Vip.GreyText)
                    nz.forEach { (code, b) -> BalanceLine(b, curMap[code], big = true) }
                    lines.groupBy { it.entry.currencyCode }.forEach { (code, ls) ->
                        val cs = CustomerSummary.of(ls.map { TxType.fromCode(it.entry.type) to it.entry.accountDelta })
                        if (cs.taken != 0L || cs.paid != 0L) {
                            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Vip.GreyLine)
                            Text("إجمالي ما أخذه: " + money(cs.taken, curMap[code]))
                            Text("إجمالي ما سدّده: " + money(cs.paid, curMap[code]))
                            Text("المتبقي عليه لنا: " + money(cs.remaining, curMap[code]), fontWeight = FontWeight.Bold)
                        }
                    }
                    account?.phone?.let { ph ->
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton({ ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$ph"))) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Vip.Black)) { Text("اتصال  $ph") }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("تصفية", Modifier.weight(1f)) { dlg = "settle" }
                    GhostButton("تحويل", Modifier.weight(1f)) { dlg = "transfer" }
                    GhostButton("تعديل", Modifier.weight(1f)) { dlg = "edit" }
                    GhostButton("السجل", Modifier.weight(1f)) { onStatement(accountId) }
                }
                SectionTitle("سجل العمليات (${lines.size})")
                if (lines.isNotEmpty()) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("بحث في عمليات الحساب") })
            }
            val shown = lines.filter { l -> query.isBlank() || (l.entry.details ?: "").contains(query, true) ||
                (l.entry.notes ?: "").contains(query, true) || l.entry.amountMinor.toString().contains(query.replace(",", "")) }
            if (shown.isEmpty()) item { EmptyState(if (lines.isEmpty()) "لا توجد عمليات لهذا الحساب بعد، اضغط + لإضافة أول عملية" else "لا توجد نتائج") }
            items(shown, key = { it.entry.id }) { l ->
                val e = l.entry
                val cu = curMap[e.currencyCode]
                val isRev = e.reversalOfUuid != null
                val col = if (e.accountDelta == 0L) Vip.GreyText else sideColor(e.accountDelta)
                Row(Modifier.fillMaxWidth().clickable { selected = e }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (e.accountDelta < 0) "▲" else if (e.accountDelta > 0) "▼" else "●", color = col, modifier = Modifier.width(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            TxLabels.label(TxType.fromCode(e.type), isRev) + if (l.reversed) "  (تم عكسها)" else "",
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(listOfNotNull(fmtDate(e.occurredAt), e.actualOccurredAt?.let { "حدثت فعليًا " + fmtDate(it) }, e.details?.takeIf { it.isNotBlank() }).joinToString(" · "),
                            color = Vip.GreyText, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(money(e.amountMinor, cu), color = col, fontWeight = FontWeight.Bold)
                        Text("الرصيد: " + sideWord(l.balanceAfter) + " " + money(kotlin.math.abs(l.balanceAfter), cu),
                            color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
                    }
                }
                HorizontalDivider(color = Vip.GreyLine)
            }
        }
    }

    account?.let { a ->
        when (dlg) {
            "settle" -> SettleDialog(c, a, balances, currencies) { dlg = null }
            "transfer" -> TransferDialog(c, a, currencies) { dlg = null }
            "edit" -> EditAccountDialog(c, a) { dlg = null }
        }
    }
    selected?.let { e ->
        EntrySheet(remember { EntryOps(c) }, e, curMap[e.currencyCode], onClose = { selected = null },
            onEdit = { selected = null; onEdit(e.id) }, onCorrect = { selected = null; onCorrect(e.id) })
    }
}

