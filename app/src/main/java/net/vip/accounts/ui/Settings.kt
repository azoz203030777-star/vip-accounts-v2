package net.vip.accounts.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.vip.accounts.AppContainer
import net.vip.accounts.data.*
import net.vip.accounts.domain.*
import java.util.UUID

@Composable
fun MoreScreen(pad: PaddingValues, onOpen: (String) -> Unit) {
    val links = listOf(
        "cash" to "الصندوق", "olddebt" to "الدين القديم", "incexp" to "المصروفات والدخل الآخر", "dist" to "الموزعون والوكلاء",
        "recurring" to "العمليات المتكررة", "backup" to "النسخ الاحتياطي والاستعادة", "security" to "الأمان والقفل",
        "currencies" to "العملات", "categories" to "التصنيفات", "types" to "أنواع الحسابات", "display" to "العرض وحجم الخط", "about" to "عن التطبيق",
    )
    LazyColumn(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, pad.calculateBottomPadding() + 24.dp)) {
        item { Text("المزيد", style = MaterialTheme.typography.titleLarge); Spacer(Modifier.height(8.dp)) }
        items(links) { (k, l) ->
            Row(Modifier.fillMaxWidth().clickable { onOpen(k) }.padding(vertical = 16.dp)) { Text(l, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text("‹", color = Vip.GreyText) }
            HorizontalDivider(color = Vip.GreyLine)
        }
    }
}

@Composable
fun SettingsHost(c: AppContainer, section: String, onBack: () -> Unit) {
    val title = mapOf("recurring" to "العمليات المتكررة", "backup" to "النسخ الاحتياطي والاستعادة", "security" to "الأمان والقفل", "currencies" to "العملات",
        "categories" to "التصنيفات", "types" to "أنواع الحسابات", "display" to "العرض وحجم الخط", "about" to "عن التطبيق")[section] ?: ""
    Scaffold(topBar = { SubTopBar(title, onBack) }, containerColor = androidx.compose.ui.graphics.Color.White) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScrollState().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (section) {
                "backup" -> BackupSection(c)
                "security" -> SecuritySection(c)
                "currencies" -> CurrenciesSection(c)
                "categories" -> CategoriesSection(c)
                "types" -> TypesSection(c)
                "recurring" -> RecurringSection(c)
                "display" -> DisplaySection(c)
                "about" -> AboutSection()
            }
        }
    }
}

@Composable private fun Modifier.verticalScrollState(): Modifier = this.verticalScroll(rememberScrollState())

// ---------------------------------------------------------------- النسخ الاحتياطي

@Composable
private fun BackupSection(c: AppContainer) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var withPw by remember { mutableStateOf(false) }
    var pw by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(c.prefs.autoBackup) }
    var last by remember { mutableStateOf(c.prefs.lastBackupAt) }
    var info by remember { mutableStateOf<BackupInfo?>(null) }
    var pendingBytes by remember { mutableStateOf<ByteArray?>(null) }
    var askPw by remember { mutableStateOf(false) }
    var restorePw by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var local by remember { mutableStateOf(c.backup.listLocal()) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        uri?.let { scope.launch { try { c.backup.writeTo(it, pw.ifBlank { null }.takeIf { withPw }); last = c.prefs.lastBackupAt; toast(ctx, "تم حفظ النسخة الاحتياطية") } catch (e: Exception) { toast(ctx, "تعذر حفظ النسخة") } } }
    }
    fun tryInspect(bytes: ByteArray, password: String?) = scope.launch {
        try { info = c.backup.inspect(bytes, password); askPw = false; err = null }
        catch (e: BackupException) { err = e.message; askPw = BackupCrypto.isEncrypted(bytes) }
        catch (e: Exception) { err = "تعذرت قراءة الملف" }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let {
            scope.launch {
                val b = try { ctx.contentResolver.openInputStream(it)!!.use { s -> s.readBytes() } } catch (e: Exception) { toast(ctx, "تعذر فتح الملف"); return@launch }
                pendingBytes = b
                if (BackupCrypto.isEncrypted(b)) { askPw = true; restorePw = "" } else tryInspect(b, null)
            }
        }
    }

    SoftCard {
        Text("آخر نسخة: " + if (last == 0L) "لم تُنشأ نسخة بعد" else fmtDateTime(last), fontWeight = FontWeight.Bold)
        Text("النسخة تشمل كل الحسابات والعمليات والإعدادات. احفظها خارج الهاتف (واتساب، بريد، فلاشة).", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
    }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Switch(withPw, { withPw = it }); Spacer(Modifier.width(8.dp)); Text("حماية النسخة بكلمة مرور") }
    if (withPw) OutlinedTextField(pw, { pw = it }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور (احفظها: لا يمكن استرجاع النسخة بدونها)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
    PrimaryButton("حفظ نسخة احتياطية الآن", enabled = !withPw || pw.length >= 4) { save.launch("vip-backup-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ENGLISH).format(java.util.Date()) + ".vipbak") }
    GhostButton("مشاركة نسخة (واتساب / بريد)", Modifier.fillMaxWidth()) {
        scope.launch { try { val f = c.backup.autoBackup(); last = c.prefs.lastBackupAt; local = c.backup.listLocal(); Share.send(ctx, f, "application/octet-stream", "نسخة VIP احتياطية") } catch (e: Exception) { toast(ctx, "تعذر إنشاء النسخة") } }
    }
    SectionTitle("النسخ التلقائي")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("off" to "إيقاف", "daily" to "يوميًا", "weekly" to "أسبوعيًا").forEach { (k, l) ->
            FilterChip(mode == k, { mode = k; c.prefs.autoBackup = k; Scheduler.apply(ctx, k) }, { Text(l) })
        }
    }
    Text("تُحفظ النسخ التلقائية داخل التطبيق (آخر 7). للأمان الكامل انسخ نسخة خارج الهاتف أيضًا.", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
    if (local.isNotEmpty()) {
        SectionTitle("نسخ داخل التطبيق")
        local.take(8).forEach { f ->
            Row(Modifier.fillMaxWidth().clickable {
                scope.launch { val b = f.readBytes(); pendingBytes = b; tryInspect(b, null) }
            }.padding(vertical = 8.dp)) { Text(f.name, Modifier.weight(1f)); Text(fmtDateTime(f.lastModified()), color = Vip.GreyText) }
            HorizontalDivider(color = Vip.GreyLine)
        }
    }
    SectionTitle("الاستعادة")
    GhostButton("استعادة من ملف نسخة", Modifier.fillMaxWidth()) { open.launch(arrayOf("*/*")) }
    err?.let { Text(it, color = Vip.Negative) }

    if (askPw) AlertDialog(onDismissRequest = { askPw = false }, title = { Text("النسخة محمية") }, text = {
        OutlinedTextField(restorePw, { restorePw = it }, label = { Text("كلمة المرور") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
    }, confirmButton = { Button({ pendingBytes?.let { tryInspect(it, restorePw) } }) { Text("فتح") } }, dismissButton = { TextButton({ askPw = false }) { Text("إلغاء", color = Vip.Black) } })

    info?.let { i ->
        AlertDialog(onDismissRequest = { info = null }, title = { Text("استعادة النسخة؟") }, text = {
            Text("تاريخ النسخة: ${fmtDateTime(i.meta.createdAt)}\nالحسابات: ${i.meta.accounts}\nالعمليات: ${i.meta.entries}\n\nستُستبدل كل البيانات الحالية بهذه النسخة. تُحفظ نسخة أمان من بياناتك الحالية تلقائيًا قبل الاستعادة، ثم يُعاد تشغيل التطبيق.")
        }, confirmButton = { Button({ info = null; scope.launch { try { c.backup.restore(i) } catch (e: Exception) { toast(ctx, "فشلت الاستعادة، بياناتك الحالية لم تتغير") } } }) { Text("استعادة") } },
            dismissButton = { TextButton({ info = null }) { Text("إلغاء", color = Vip.Black) } })
    }
}

// ---------------------------------------------------------------- الأمان

@Composable
private fun SecuritySection(c: AppContainer) {
    val ctx = LocalContext.current
    var hasPin by remember { mutableStateOf(c.prefs.hasPin) }
    var bio by remember { mutableStateOf(c.prefs.biometric) }
    var dlg by remember { mutableStateOf(false) }
    var p1 by remember { mutableStateOf("") }; var p2 by remember { mutableStateOf("") }; var err by remember { mutableStateOf<String?>(null) }
    SoftCard {
        Text(if (hasPin) "رمز القفل مُفعَّل" else "رمز القفل غير مُفعَّل", fontWeight = FontWeight.Bold)
        Text("يُطلب الرمز عند فتح التطبيق وبعد خروجه للخلفية أكثر من 30 ثانية.", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
    }
    PrimaryButton(if (hasPin) "تغيير الرمز" else "تفعيل رمز القفل") { p1 = ""; p2 = ""; err = null; dlg = true }
    if (hasPin) {
        GhostButton("إلغاء القفل", Modifier.fillMaxWidth()) { c.prefs.clearPin(); hasPin = false; bio = false }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("فتح بالبصمة", Modifier.weight(1f))
            Switch(bio, { bio = it; c.prefs.biometric = it })
        }
    }
    var sec by remember { mutableStateOf(c.secureScreen.value) }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text("إخفاء محتوى الشاشة"); Text("يمنع لقطات الشاشة ويخفي التطبيق في قائمة التطبيقات الأخيرة", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium) }
        Switch(sec, { sec = it; c.prefs.secureScreen = it; c.secureScreen.value = it })
    }
    if (dlg) AlertDialog(onDismissRequest = { dlg = false }, title = { Text("رمز القفل (4 إلى 8 أرقام)") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(p1, { p1 = it.filter(Char::isDigit).take(8) }, label = { Text("الرمز") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            OutlinedTextField(p2, { p2 = it.filter(Char::isDigit).take(8) }, label = { Text("أعد كتابة الرمز") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            Text("إن نسيت الرمز لا يمكن استرجاعه إلا بمسح بيانات التطبيق، فاحتفظ بنسخة احتياطية.", color = Vip.Warning, style = MaterialTheme.typography.labelMedium)
            err?.let { Text(it, color = Vip.Negative) }
        }
    }, confirmButton = { Button({
        if (!PinHash.valid(p1)) err = "الرمز يجب أن يكون من 4 إلى 8 أرقام" else if (p1 != p2) err = "الرمزان غير متطابقين" else { c.prefs.setPin(p1); hasPin = true; dlg = false; toast(ctx, "تم تفعيل القفل") }
    }) { Text("حفظ") } }, dismissButton = { TextButton({ dlg = false }) { Text("إلغاء", color = Vip.Black) } })
}

// ---------------------------------------------------------------- العملات / التصنيفات / الأنواع

@Composable
private fun CurrenciesSection(c: AppContainer) {
    val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    val list by remember { c.db.ref().allCurrencies() }.collectAsStateWithLifecycle(emptyList())
    var add by remember { mutableStateOf(false) }
    list.forEach { cu ->
        SoftCard {
            Text("${cu.name} (${cu.code}) ${cu.symbol}" + if (cu.isDefault) "  — الافتراضية" else "", fontWeight = FontWeight.Bold)
            Text("الخانات العشرية: ${cu.decimals}", color = Vip.GreyText)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!cu.isDefault) GhostButton("جعلها افتراضية") { scope.launch { c.db.ref().setDefaultCurrency(cu.code) } }
                if (!cu.isDefault) GhostButton(if (cu.isActive) "إخفاء" else "إظهار") { scope.launch { c.db.ref().updateCurrency(cu.copy(isActive = !cu.isActive)) } }
            }
        }
    }
    Text("لا تُجمع العملات معًا في أي شاشة أو تقرير. لا تُحذف عملة عليها عمليات؛ تُخفى فقط.", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
    PrimaryButton("إضافة عملة") { add = true }
    if (add) {
        var code by remember { mutableStateOf("") }; var name by remember { mutableStateOf("") }; var sym by remember { mutableStateOf("") }; var dec by remember { mutableStateOf(2) }
        AlertDialog(onDismissRequest = { add = false }, title = { Text("عملة جديدة") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(code, { code = it.uppercase().take(5) }, label = { Text("الرمز (مثل EUR)") }, singleLine = true)
                OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true)
                OutlinedTextField(sym, { sym = it }, label = { Text("الرمز المختصر") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(0, 2).forEach { d -> FilterChip(dec == d, { dec = d }, { Text("$d خانات") }) } }
            }
        }, confirmButton = { Button({
            if (code.length < 2 || name.isBlank()) toast(ctx, "أكمل البيانات") else scope.launch { c.db.ref().insertCurrency(CurrencyEntity(code, name.trim(), sym.ifBlank { code }, dec)); add = false }
        }) { Text("حفظ") } }, dismissButton = { TextButton({ add = false }) { Text("إلغاء", color = Vip.Black) } })
    }
}

@Composable
private fun CategoriesSection(c: AppContainer) {
    val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    val list by remember { c.db.ref().allCategories() }.collectAsStateWithLifecycle(emptyList())
    var kind by remember { mutableStateOf("expense") }
    var name by remember { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(kind == "expense", { kind = "expense" }, { Text("المصروفات") }); FilterChip(kind == "income", { kind = "income" }, { Text("الإيرادات") })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        OutlinedTextField(name, { name = it }, Modifier.weight(1f), singleLine = true, label = { Text("تصنيف جديد") })
        Button({ if (name.isNotBlank()) { val n = name.trim(); name = ""; scope.launch { c.db.ref().insertCategory(CategoryEntity(uuid = UUID.randomUUID().toString(), name = n, kind = kind)) } } }) { Text("إضافة") }
    }
    list.filter { it.kind == kind }.forEach { ct ->
        var edit by remember(ct) { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(ct.name + if (ct.archived) " (مؤرشف)" else "", Modifier.weight(1f), color = if (ct.archived) Vip.GreyText else Vip.Black)
            TextButton({ edit = true }) { Text("تعديل", color = Vip.Black) }
            TextButton({
                scope.launch {
                    val used = c.db.ledger().categoryUsage(ct.id)
                    if (used > 0) { c.db.ref().updateCategory(ct.copy(archived = !ct.archived)); toast(ctx, "التصنيف مستخدم فتمت أرشفته بدل حذفه") }
                    else { c.db.ref().deleteCategory(ct.id) }
                }
            }) { Text("حذف", color = Vip.Negative) }
        }
        HorizontalDivider(color = Vip.GreyLine)
        if (edit) { var n by remember { mutableStateOf(ct.name) }
            AlertDialog(onDismissRequest = { edit = false }, title = { Text("تعديل التصنيف") }, text = { OutlinedTextField(n, { n = it }, singleLine = true) },
                confirmButton = { Button({ if (n.isNotBlank()) scope.launch { c.db.ref().updateCategory(ct.copy(name = n.trim())); edit = false } }) { Text("حفظ") } },
                dismissButton = { TextButton({ edit = false }) { Text("إلغاء", color = Vip.Black) } }) }
    }
}

@Composable
private fun TypesSection(c: AppContainer) {
    val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    val list by remember { c.db.ref().allAccountTypes() }.collectAsStateWithLifecycle(emptyList())
    var name by remember { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        OutlinedTextField(name, { name = it }, Modifier.weight(1f), singleLine = true, label = { Text("نوع جديد") })
        Button({ if (name.isNotBlank()) { val n = name.trim(); name = ""; scope.launch { c.db.ref().insertAccountType(AccountTypeEntity(name = n)) } } }) { Text("إضافة") }
    }
    list.forEach { t ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(t.name + if (t.archived) " (مؤرشف)" else "", Modifier.weight(1f))
            TextButton({
                scope.launch {
                    if (c.db.ref().accountsOfType(t.id) > 0) { c.db.ref().updateAccountType(t.copy(archived = !t.archived)); toast(ctx, "النوع مستخدم فتمت أرشفته بدل حذفه") }
                    else c.db.ref().deleteAccountType(t.id)
                }
            }) { Text("حذف", color = Vip.Negative) }
        }
        HorizontalDivider(color = Vip.GreyLine)
    }
}

// ---------------------------------------------------------------- العمليات المتكررة

@Composable
private fun RecurringSection(c: AppContainer) {
    val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    val rules by remember { c.db.ref().rules() }.collectAsStateWithLifecycle(emptyList())
    val currencies by remember { c.db.ref().currencies() }.collectAsStateWithLifecycle(emptyList())
    var add by remember { mutableStateOf(false) }
    Text("تُولَّد العملية تلقائيًا عند فتح التطبيق وبشكل يومي، مرة واحدة فقط لكل موعد (لا تتكرر أبدًا).", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
    PrimaryButton("إضافة عملية متكررة") { add = true }
    rules.forEach { r ->
        val cu = currencies.firstOrNull { it.code == r.currencyCode }
        SoftCard {
            Text(TxLabels.label(TxType.fromCode(r.type), false) + " — " + money(r.amountMinor, cu) + " — " + Freq.of(r.frequency).ar, fontWeight = FontWeight.Bold)
            Text("من ${r.startDate}" + (r.endDate?.let { " إلى $it" } ?: "") + (r.details?.let { " · $it" } ?: ""), color = Vip.GreyText)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Switch(r.active, { v -> scope.launch { c.db.ref().updateRule(r.copy(active = v)) } }); Text(if (r.active) "مُفعّلة" else "متوقفة")
                Spacer(Modifier.weight(1f))
                TextButton({ scope.launch { c.db.ref().deleteRule(r.id) } }) { Text("حذف القاعدة", color = Vip.Negative) }
            }
        }
    }
    if (add) {
        var type by remember { mutableStateOf(TxType.EXPENSE) }; var acc by remember { mutableStateOf<AccountEntity?>(null) }
        var cur by remember { mutableStateOf(currencies.firstOrNull { it.isDefault }?.code ?: currencies.firstOrNull()?.code) }
        var amount by remember { mutableStateOf("") }; var det by remember { mutableStateOf("") }; var f by remember { mutableStateOf(Freq.MONTHLY) }
        AlertDialog(onDismissRequest = { add = false }, title = { Text("عملية متكررة") }, text = {
            Column(Modifier.verticalScrollState(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { TxLabels.addable.forEach { t -> FilterChip(type == t, { type = t }, { Text(TxLabels.label(t, false)) }) } }
                if (type !in setOf(TxType.INCOME, TxType.EXPENSE) || true) AccountField(c, acc, if (TxLabels.accountRequired(type)) "الحساب (مطلوب)" else "الحساب (اختياري)") { acc = it }
                OutlinedTextField(amount, { amount = it }, label = { Text("المبلغ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                CurrencyChips(currencies, cur) { cur = it }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { Freq.entries.forEach { x -> FilterChip(f == x, { f = x }, { Text(x.ar) }) } }
                OutlinedTextField(det, { det = it }, label = { Text("التفاصيل") })
                Text("تبدأ من اليوم.", color = Vip.GreyText, style = MaterialTheme.typography.labelMedium)
            }
        }, confirmButton = { Button({
            scope.launch {
                val cu = currencies.first { it.code == cur }
                val m = MoneyFormat.parse(amount, cu.decimals)
                if (m == null || m <= 0) { toast(ctx, "أدخل مبلغًا صحيحًا"); return@launch }
                if (TxLabels.accountRequired(type) && acc == null) { toast(ctx, "اختر الحساب"); return@launch }
                c.ready.join()
                val box = if (type in setOf(TxType.RECEIPT, TxType.PAYMENT, TxType.INCOME, TxType.EXPENSE)) c.db.ref().mainCashBox()?.id else null
                c.db.ref().insertRule(RecurringRuleEntity(type = type.code, accountId = acc?.id, cashBoxId = box, currencyCode = cu.code, amountMinor = m,
                    details = det.ifBlank { null }, frequency = f.code, startDate = java.time.LocalDate.now().toString()))
                try { c.repo.runRecurring() } catch (e: Exception) {}
                add = false
            }
        }) { Text("حفظ") } }, dismissButton = { TextButton({ add = false }) { Text("إلغاء", color = Vip.Black) } })
    }
}

// ---------------------------------------------------------------- العرض + عن التطبيق

@Composable
private fun DisplaySection(c: AppContainer) {
    var s by remember { mutableStateOf(c.fontScale.floatValue) }
    Text("حجم الخط: ${(s * 100).toInt()}%", fontWeight = FontWeight.Bold)
    Slider(s, { s = it; c.fontScale.floatValue = it }, valueRange = 0.85f..1.4f, onValueChangeFinished = { c.prefs.fontScale = s },
        colors = SliderDefaults.colors(thumbColor = Vip.Red, activeTrackColor = Vip.Red))
    SoftCard { Text("معاينة: ٠١٢٣ 1,250,000 ر.ي — شبكة إستراحة VIP") }
}

@Composable
private fun AboutSection() {
    SoftCard {
        Text("شبكة إستراحة VIP — برنامج الحسابات", style = MaterialTheme.typography.titleMedium)
        Text("يعمل بالكامل دون إنترنت. كل البيانات على هاتفك فقط.")
        Text("الإصدار 1.0", color = Vip.GreyText)
    }
    Text("الأرصدة تُحسب دائمًا من مجموع القيود ولا تُخزَّن منفصلة، لذلك تتطابق في كل الشاشات والتقارير. «له» = نحن مدينون له، «عليه» = هو مدين لنا.", color = Vip.GreyText)
}
