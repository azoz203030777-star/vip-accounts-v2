package net.vip.accounts.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.vip.accounts.data.CurrencyEntity
import net.vip.accounts.domain.LedgerRules
import net.vip.accounts.domain.MoneyFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun fmtDate(ms: Long): String = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(Date(ms))
fun fmtDateTime(ms: Long): String = SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.ENGLISH).format(Date(ms))

fun money(minor: Long, c: CurrencyEntity?): String =
    MoneyFormat.format(minor, c?.decimals ?: 0) + (c?.symbol?.let { " $it" } ?: "")

/** لون واتجاه الرصيد: سالب = عليه (مدين لنا) أخضر ▲، موجب = له (نحن مدينون) أحمر ▼. */
fun sideColor(balance: Long): Color = when (LedgerRules.sideOf(balance)) {
    LedgerRules.Side.OURS -> Vip.Positive
    LedgerRules.Side.THEIRS -> Vip.Negative
    LedgerRules.Side.SETTLED -> Vip.GreyText
}
fun sideArrow(balance: Long) = if (balance < 0) "▲" else if (balance > 0) "▼" else "●"
fun sideWord(balance: Long) = if (balance < 0) "هو عليه لنا" else if (balance > 0) "نحن علينا له" else "مسوّى"

@Composable
fun BalanceLine(balance: Long, c: CurrencyEntity?, big: Boolean = false) {
    val col = sideColor(balance)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(sideArrow(balance), color = col, style = MaterialTheme.typography.labelMedium)
        Text(sideWord(balance), color = col, style = MaterialTheme.typography.labelMedium)
        Text(
            money(kotlin.math.abs(balance), c), color = col, fontWeight = FontWeight.Bold,
            style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Vip.GreyText, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(18.dp).background(Vip.Red, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, color = Vip.Black)
    }
}

@Composable
fun SoftCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = Color.White, border = BorderStroke(1.dp, Vip.GreyLine), shadowElevation = 3.dp,
    ) { Column(Modifier.padding(16.dp), content = content) }
}
