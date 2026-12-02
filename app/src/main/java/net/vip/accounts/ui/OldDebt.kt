package net.vip.accounts.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import java.util.UUID

/** الدين القديم: حساب مستقل (نوعه «دين قديم»). سداده «دفعنا له» ولا يُحسب مصروفًا تشغيليًا. */
@Composable
fun OldDebtScreen(c: AppContainer, onBack: () -> Unit, onOpenAccount: (Long) -> Unit, onPay: (Long) -> Unit, onIncrease: (Long) -> Unit) {
    val (rows, currencies, _) = rememberLedger(c)
    val curMap = currencies.associateBy { it.code }
    val accounts by remember { c.db.ref().accounts() }.collectAsStateWithLifecycle(emptyList())
    val types by remember { c.db.ref().allAccountTypes() }.collectAsStateWithLifecycle(emptyList())
    val typeId = types.firstOrNull { it.name == Words.OLD_DEBT_TYPE }?.id
    val debts = accounts.filter { typeId != null && it.typeId == typeId && !it.archived }
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("الدين القديم") }; var amount by remember { mutableStateOf("") }; var err by remember { mutableStateOf<String?>(null) }

    Scaffold(topBar = { SubTopBar("الدين القديم", onBack) }, containerColor = androidx.compose.ui.graphics.Color.White) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("حساب مستقل للدين الذي علينا. كل دفعة نسدّدها تُسجَّل «دفعنا له» وتنقص المتبقي، ولا تُحسب ضمن المصروفات.", color = Vip.GreyText)
            debts.forEach { a ->
                val mine = rows.filter { it.accountId == a.id }
                val cur = mine.firstOrNull()?.currency ?: a.defaultCurrency ?: "YER"
                val bal = mine.filter { it.currency == cur }.sumOf { it.accountDelta }
                val paid = mine.filter { it.currency == cur && it.type == TxType.PAYMENT }.sumOf(Reports::signed)
                val cu = curMap[cur]
                RaisedCard {
                    Text(a.name, style = MaterialTheme.typography.titleMedium)
                    Text("إجمالي الدين: " + money(maxOf(0L, bal) + paid, cu))
                    Text("ما سددناه: " + money(paid, cu), color = Vip.Positive)
                    Text("المتبقي علينا: " + money(maxOf(0L, bal), cu), color = Vip.Negative, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineMedium)
                }
                VipButton("تسجيل دفعة سددناها", { onPay(a.id) }, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("زيادة الدين", Modifier.weight(1f)) { onIncrease(a.id) }
                    GhostButton("سجل الحساب", Modifier.weight(1f)) { onOpenAccount(a.id) }
                }
            }
            if (debts.isEmpty()) {
                SoftCard {
                    Text("لم يُسجَّل دين قديم بعد", fontWeight = FontWeight.Bold)
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("اسم الدين") }, singleLine = true)
                    OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("إجمالي الدين الذي علينا") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    err?.let { Text(it, color = Vip.Negative) }
                }
                VipButton("إنشاء حساب الدين القديم", {
                    scope.launch {
                        try {
                            c.ready.join()
                            val cu = currencies.first { it.isDefault }
                            val m = MoneyFormat.parse(amount, cu.decimals) ?: throw LedgerException("أدخل إجمالي الدين")
                            val tid = typeId ?: throw LedgerException("نوع الحساب غير موجود")
                            c.repo.createAccount(AccountEntity(uuid = UUID.randomUUID().toString(), name = name.trim().ifBlank { "الدين القديم" }, typeId = tid,
                                defaultCurrency = cu.code, createdAt = System.currentTimeMillis()), openingMinor = m, openingSign = 1, openingCurrency = cu.code)
                            toast(ctx, "تم إنشاء حساب الدين القديم")
                        } catch (e: LedgerException) { err = e.message } catch (e: Exception) { err = "تعذر الحفظ" }
                    }
                }, Modifier.fillMaxWidth())
            }
        }
    }
}
