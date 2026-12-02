package net.vip.accounts.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import net.vip.accounts.AppContainer
import net.vip.accounts.domain.AccountSort

private val sortLabels = listOf(
    AccountSort.NAME to "الاسم", AccountSort.MOST_WE_OWE to "الأكثر علينا له", AccountSort.MOST_OWED_TO_US to "الأكثر عليه لنا",
    AccountSort.LAST_ACTIVITY to "آخر نشاط", AccountSort.NEWEST to "الأحدث",
)

@Composable
fun AccountsScreen(c: AppContainer, padding: PaddingValues, onOpen: (Long) -> Unit) {
    val vm: AccountsVM = viewModel(factory = vmFactory { AccountsVM(c) })
    val rows by vm.rows.collectAsStateWithLifecycle()
    val currencies by vm.currencies.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val cur by vm.currency.collectAsStateWithLifecycle()
    val hideZero by vm.hideZero.collectAsStateWithLifecycle()
    val total by vm.totalCount.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }
    val curMap = currencies.associateBy { it.code }

    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        Text("الحسابات", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        OutlinedTextField(
            query, { vm.query.value = it }, Modifier.fillMaxWidth().padding(16.dp, 8.dp),
            placeholder = { Text("ابحث بالاسم أو الهاتف أو المبلغ") }, singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sortLabels.forEach { (s, l) -> FilterChip(sort == s, { vm.sort.value = s }, { Text(l) }) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            currencies.forEach { cu -> FilterChip(cur == cu.code, { vm.currency.value = cu.code }, { Text(cu.name) }) }
            FilterChip(hideZero, { vm.hideZero.value = !hideZero }, { Text("إخفاء الصفري") })
        }
        if (total == 0) {
            EmptyState("لا توجد حسابات حتى الآن، اضغط «إضافة حساب» لإضافة أول حساب", Modifier.weight(1f))
        } else if (rows.isEmpty()) {
            EmptyState("لا توجد نتائج مطابقة", Modifier.weight(1f))
        } else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 96.dp)) {
            items(rows, key = { it.id }) { r ->
                Row(Modifier.fillMaxWidth().clickable { onOpen(r.id) }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            listOfNotNull(r.phone, r.lastAt?.let { "آخر نشاط " + fmtDate(it) }, if (r.archived) "مؤرشف" else null).joinToString(" · "),
                            color = Vip.GreyText, style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        val nz = r.balances.filter { it.value != 0L }
                        if (nz.isEmpty()) Text("مسوّى", color = Vip.GreyText)
                        nz.forEach { (code, b) -> BalanceLine(b, curMap[code]) }
                    }
                }
                HorizontalDivider(color = Vip.GreyLine)
            }
        }
        Button({ showAdd = true }, Modifier.fillMaxWidth().padding(16.dp, 8.dp, 16.dp, padding.calculateBottomPadding() + 8.dp).height(52.dp)) { Text("إضافة حساب") }
    }
    if (showAdd) AddAccountDialog(c, onDismiss = { showAdd = false }, onCreated = { showAdd = false; onOpen(it) })
}

/** إنشاء حساب سريع: الاسم فقط إلزامي. رصيد افتتاحي اختياري يُسجَّل كحركة. */
@Composable
fun AddAccountDialog(c: AppContainer, onDismiss: () -> Unit, onCreated: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var opening by remember { mutableStateOf("") }
    var sign by remember { mutableIntStateOf(-1) } // الافتراضي: هو عليه لنا
    var cur by remember { mutableStateOf<String?>(null) }
    var typeId by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val currencies by produceState(emptyList<net.vip.accounts.data.CurrencyEntity>()) { c.ready.join(); value = c.db.ref().currenciesNow() }
    val types by produceState(emptyList<net.vip.accounts.data.AccountTypeEntity>()) { c.ready.join(); c.db.ref().accountTypes().collect { value = it } }
    if (cur == null && currencies.isNotEmpty()) cur = currencies.first().code

    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("حساب جديد") },
        text = {
            Column(Modifier.verticalScrollCompat(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("اسم الحساب (مطلوب)") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("رقم الهاتف (اختياري)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                Text("النوع (اختياري)", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    types.forEach { t -> FilterChip(typeId == t.id, { typeId = if (typeId == t.id) null else t.id }, { Text(t.name) }) }
                }
                OutlinedTextField(opening, { opening = it }, label = { Text("رصيد افتتاحي (اختياري)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                if (opening.isNotBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(sign == -1, { sign = -1 }, { Text("هو عليه لنا") })
                        FilterChip(sign == 1, { sign = 1 }, { Text("نحن علينا له") })
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        currencies.forEach { cu -> FilterChip(cur == cu.code, { cur = cu.code }, { Text(cu.name) }) }
                    }
                }
                error?.let { Text(it, color = Vip.Negative) }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    val (id, err) = createAccountFrom(c, name, phone, typeId, cur, opening, sign, currencies)
                    busy = false
                    if (err != null) error = err else onCreated(id!!)
                }
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onDismiss) { Text("إلغاء", color = Vip.Black) } },
    )
}

@Composable
private fun Modifier.verticalScrollCompat(): Modifier = this.then(Modifier.verticalScroll(rememberScrollState()))
