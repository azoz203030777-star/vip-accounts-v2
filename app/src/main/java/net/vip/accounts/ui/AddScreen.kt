package net.vip.accounts.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import net.vip.accounts.AppContainer
import net.vip.accounts.domain.MoneyFormat
import net.vip.accounts.domain.TxLabels
import net.vip.accounts.domain.TxType
import java.util.Calendar
import java.util.TimeZone

private fun hint(t: TxType) = when (t) {
    TxType.SALE_CASH -> "بيع كروت نقدًا: يدخل المبلغ الصندوق ويُحسب ضمن المبيعات. اسم العميل اختياري ولا يتغير رصيده."
    TxType.SALE_CREDIT -> "بيع كروت آجل: يُضاف المبلغ على ما هو عليه لنا ويُحسب ضمن المبيعات. لا يتحرك الصندوق."
    TxType.OWED_TO_HIM -> "مبلغ نحن علينا له. لا يتحرك الصندوق ولا يُحسب مبيعات."
    TxType.OWED_BY_HIM -> "مبلغ هو عليه لنا (غير مبيعات كروت). لا يتحرك الصندوق."
    TxType.RECEIPT -> "استلمنا منه مبلغًا: يدخل الصندوق وينقص ما هو عليه لنا. لا يُحسب مبيعات جديدة."
    TxType.PAYMENT -> "دفعنا له مبلغًا: يخرج من الصندوق وينقص ما علينا له (يصلح لسداد الدين القديم). لا يُحسب مصروفًا."
    TxType.INCOME -> "دخل للصندوق (غير مبيعات). الحساب اختياري."
    TxType.EXPENSE -> "خرج من الصندوق كمصروف تشغيلي. اختر التصنيف. الحساب اختياري."
    else -> ""
}

/** يدمج تاريخ منتقي التواريخ (UTC منتصف الليل) مع الوقت الحالي محليًا، فيبقى ترتيب اليوم الواحد صحيحًا. */
private fun pickedToLocal(utcMidnight: Long, nowMs: Long = System.currentTimeMillis()): Long {
    val u = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMidnight }
    val now = Calendar.getInstance().apply { timeInMillis = nowMs }
    return Calendar.getInstance().apply {
        set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH),
            now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), now.get(Calendar.SECOND))
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddScreen(c: AppContainer, type: TxType, accountId: Long?, editId: Long?, correctId: Long?, onBack: () -> Unit) {
    val vm: AddVM = viewModel(factory = vmFactory { AddVM(c, type, accountId, editId, correctId) })
    val ctx = LocalContext.current
    var showDate by remember { mutableStateOf(false) }

    LaunchedEffect(vm.done) {
        if (vm.done) { Toast.makeText(ctx, "تم الحفظ بنجاح", Toast.LENGTH_SHORT).show(); onBack() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(when (vm.mode) { "edit" -> "تعديل عملية"; "correct" -> "عكس وتصحيح عملية"; else -> "إضافة عملية" }) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
            )
        },
        bottomBar = {
            Column(Modifier.navigationBarsPadding().imePadding().padding(16.dp)) {
                vm.error?.let { Text(it, color = Vip.Negative, modifier = Modifier.padding(bottom = 8.dp)) }
                VipButton(if (vm.mode == "correct") "حفظ التصحيح" else "حفظ", { vm.save() }, Modifier.fillMaxWidth(), enabled = !vm.saving && vm.loaded)
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (vm.mode == "correct") SoftCard {
                Text("سيُسجَّل قيد عكسي يلغي أثر العملية الأصلية ثم القيد الصحيح، بتاريخ اليوم. تبقى العملية الأصلية محفوظة ويظهر الأثر في الحساب وسجل التدقيق.", color = Vip.Warning)
            }
            // نوع العملية
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TxLabels.addable.forEach { t ->
                    FilterChip(vm.type == t, { vm.onType(t) }, { Text(TxLabels.label(t)) })
                }
            }
            Text(hint(vm.type), color = Vip.GreyText, style = MaterialTheme.typography.bodyMedium)

            // الحساب
            val required = TxLabels.accountRequired(vm.type)
            val acc = vm.account
            if (acc != null) {
                SoftCard(Modifier.clickable { vm.clearAccount() }) {
                    Text(acc.name, fontWeight = FontWeight.Bold)
                    Text("اضغط لتغيير الحساب", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
                }
            } else {
                OutlinedTextField(vm.query, vm::onQuery, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(if (required) "الحساب" else "الحساب (اختياري)") }, shape = RoundedCornerShape(14.dp))
                vm.suggestions.forEach { a ->
                    Text(a.name + (a.phone?.let { "  ·  $it" } ?: ""), Modifier.fillMaxWidth().clickable { vm.pick(a) }.padding(12.dp))
                    HorizontalDivider(color = Vip.GreyLine)
                }
                if (vm.query.isNotBlank() && vm.suggestions.none { it.name == vm.query.trim() })
                    OutlinedButton({ vm.quickCreate() }, Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Vip.Black)) {
                        Text("إنشاء حساب جديد «${vm.query.trim()}»")
                    }
            }

            // المبلغ
            OutlinedTextField(
                vm.amountText, vm::onAmount, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("المبلغ") }, suffix = { Text(vm.cur?.symbol ?: "") },
                textStyle = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(14.dp),
            )
            vm.cur?.let { cu ->
                MoneyFormat.parse(vm.amountText, cu.decimals)?.let { Text(money(it, cu), color = Vip.GreyText) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                vm.currencies.forEach { cu -> FilterChip(vm.currency == cu.code, { vm.onCurrency(cu.code) }, { Text(cu.name) }) }
            }

            // معاينة الأثر قبل الحفظ
            val after = vm.previewAfter()
            if (acc != null && after != null) SoftCard {
                Text("رصيد ${acc.name} بعد العملية", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
                BalanceLine(after, vm.cur)
            }

            // التاريخ
            OutlinedButton({ showDate = true }, Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Vip.Black),
                enabled = vm.mode != "correct") {
                Text("التاريخ: " + fmtDate(vm.dateMs) + if (vm.mode == "correct") " (تاريخ التصحيح اليوم)" else "")
            }

            // التصنيف
            if (vm.type == TxType.INCOME || vm.type == TxType.EXPENSE) {
                val kind = if (vm.type == TxType.INCOME) "income" else "expense"
                Text("التصنيف", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    vm.categories.filter { it.kind == kind }.forEach { cat ->
                        FilterChip(vm.categoryId == cat.id, { vm.categoryId = if (vm.categoryId == cat.id) null else cat.id }, { Text(cat.name) })
                    }
                }
            }

            OutlinedTextField(vm.details, { vm.details = it }, Modifier.fillMaxWidth(), label = { Text("التفاصيل") }, shape = RoundedCornerShape(14.dp))
            OutlinedTextField(vm.notes, { vm.notes = it }, Modifier.fillMaxWidth(), label = { Text(if (vm.mode == "correct") "سبب التصحيح" else "ملاحظات") }, shape = RoundedCornerShape(14.dp))
            Spacer(Modifier.height(12.dp))
        }
    }

    vm.backdate?.let { b ->
        AlertDialog(
            onDismissRequest = { vm.dismissBackdate() },
            title = { Text("التاريخ يسبق تصفية الحساب") },
            text = {
                Text("هذا الحساب سُوّي بتاريخ ${fmtDate(b.settlementAt)}، والعملية التي اخترتَ لها تاريخ ${fmtDate(b.requestedAt)} " +
                    "تسبق تصفية الحساب، فلا يمكن إدخالها بتاريخها القديم دون إفساد التصفية.\n\n" +
                    "إن تابعت: تُسجَّل كقيد تصحيحي بتاريخ اليوم، ويُكتب تاريخ حدوثها الفعلي (${fmtDate(b.requestedAt)}) في الملاحظات، " +
                    "ويُحفظ ذلك في سجل التدقيق.")
            },
            confirmButton = { Button({ vm.save(confirmedBackdate = true) }) { Text("تسجيل كقيد تصحيحي بتاريخ اليوم") } },
            dismissButton = { TextButton({ vm.dismissBackdate() }) { Text("رجوع", color = Vip.Black) } },
        )
    }

    if (showDate) {
        val st = rememberDatePickerState(initialSelectedDateMillis = vm.dateMs)
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = { TextButton({ st.selectedDateMillis?.let { vm.onDate(pickedToLocal(it)) }; showDate = false }) { Text("تم") } },
            dismissButton = { TextButton({ showDate = false }) { Text("إلغاء", color = Vip.Black) } },
        ) { DatePicker(st) }
    }
}
