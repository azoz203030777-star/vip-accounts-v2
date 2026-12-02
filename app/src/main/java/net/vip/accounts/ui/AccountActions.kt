package net.vip.accounts.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.vip.accounts.AppContainer
import net.vip.accounts.data.*
import net.vip.accounts.domain.*
import java.util.UUID

@Composable
fun SettleDialog(c: AppContainer, account: AccountEntity, balances: Map<String, Long>, currencies: List<CurrencyEntity>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val open = balances.filter { it.value != 0L }
    var cur by remember { mutableStateOf(open.keys.firstOrNull()) }
    val uuid = remember(cur) { UUID.randomUUID().toString() }
    var err by remember { mutableStateOf<String?>(null) }
    val cu = currencies.firstOrNull { it.code == cur }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("تصفية حساب ${account.name}") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (open.isEmpty()) Text("الحساب مصفّى أصلًا، لا يوجد ما يُصفّى.") else {
                CurrencyChips(currencies.filter { it.code in open.keys }, cur) { cur = it }
                cur?.let { Text("الرصيد الحالي: " + sideWord(open[it]!!) + " " + money(kotlin.math.abs(open[it]!!), cu), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
                Text("تصفية الحساب تصفّر الرصيد في السجل فقط ولا تحرّك الصندوق. إن دُفع أو استُلم مبلغ فعلي فسجّله أولًا كـ«دفعنا له» أو «استلمنا منه».", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
            }
            err?.let { Text(it, color = Vip.Negative) }
        }
    }, confirmButton = {
        if (open.isNotEmpty()) Button({
            scope.launch { try { c.ready.join(); c.repo.settle(uuid, account.id, cur!!, System.currentTimeMillis()); toast(ctx, "تمت تصفية الحساب"); onDismiss() } catch (e: LedgerException) { err = e.message } catch (e: Exception) { err = "تعذرت التسوية" } }
        }) { Text("تصفية الحساب") }
    }, dismissButton = { TextButton(onDismiss) { Text("إلغاء", color = Vip.Black) } })
}

@Composable
fun TransferDialog(c: AppContainer, from: AccountEntity, currencies: List<CurrencyEntity>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val uuid = remember { UUID.randomUUID().toString() }
    var to by remember { mutableStateOf<AccountEntity?>(null) }
    var cur by remember { mutableStateOf(currencies.firstOrNull { it.isDefault }?.code ?: currencies.firstOrNull()?.code) }
    var amount by remember { mutableStateOf("") }; var det by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("تحويل من ${from.name}") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AccountField(c, to, "إلى حساب") { to = it }
            OutlinedTextField(amount, { amount = it }, label = { Text("المبلغ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            CurrencyChips(currencies, cur) { cur = it }
            OutlinedTextField(det, { det = it }, label = { Text("التفاصيل") })
            Text("يُنقل المبلغ من رصيد ${from.name} إلى رصيد الحساب الآخر بنفس العملة، دون حركة صندوق.", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
            err?.let { Text(it, color = Vip.Negative) }
        }
    }, confirmButton = {
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try {
                    val cu = currencies.first { it.code == cur }
                    val m = MoneyFormat.parse(amount, cu.decimals) ?: throw LedgerException("أدخل مبلغًا صحيحًا")
                    val t = to ?: throw LedgerException("اختر الحساب المستلم")
                    c.ready.join(); c.repo.transfer(uuid, from.id, t.id, cu.code, m, System.currentTimeMillis(), det.ifBlank { null })
                    toast(ctx, "تم التحويل"); onDismiss()
                } catch (e: LedgerException) { err = e.message; busy = false } catch (e: Exception) { err = "تعذر التحويل"; busy = false }
            }
        }) { Text("تحويل") }
    }, dismissButton = { TextButton(onDismiss) { Text("إلغاء", color = Vip.Black) } })
}

@Composable
fun EditAccountDialog(c: AppContainer, a: AccountEntity, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val types by remember { c.db.ref().accountTypes() }.collectAsState(emptyList())
    var name by remember { mutableStateOf(a.name) }; var phone by remember { mutableStateOf(a.phone ?: "") }
    var notes by remember { mutableStateOf(a.notes ?: "") }; var type by remember { mutableStateOf(a.typeId) }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("تعديل الحساب") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true)
            OutlinedTextField(phone, { phone = it }, label = { Text("الهاتف") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { types.forEach { t -> FilterChip(type == t.id, { type = if (type == t.id) null else t.id }, { Text(t.name) }) } }
            OutlinedTextField(notes, { notes = it }, label = { Text("ملاحظات") })
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("مؤرشف (يختفي من القوائم ويبقى سجله)", Modifier.weight(1f))
                var arch by remember { mutableStateOf(a.archived) }
                Switch(arch, { arch = it; scope.launch { c.db.ref().updateAccount(a.copy(archived = it)) } })
            }
            err?.let { Text(it, color = Vip.Negative) }
        }
    }, confirmButton = {
        Button({
            if (name.isBlank()) { err = "الاسم مطلوب"; return@Button }
            scope.launch { c.db.ref().updateAccount(a.copy(name = name.trim(), phone = phone.ifBlank { null }, notes = notes.ifBlank { null }, typeId = type)); onDismiss() }
        }) { Text("حفظ") }
    }, dismissButton = { TextButton(onDismiss) { Text("إلغاء", color = Vip.Black) } })
}
