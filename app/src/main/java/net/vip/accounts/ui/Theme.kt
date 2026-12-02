package net.vip.accounts.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** هوية VIP: أحمر (أساسي)، أسود (نصوص)، أبيض (خلفية)، رمادي فاتح (فواصل). لا أزرق. */
object Vip {
    val Red = Color(0xFFD62018)
    val RedDark = Color(0xFFA8150F)
    val RedSoft = Color(0xFFFCEBEA)
    val Black = Color(0xFF111111)
    val Grey = Color(0xFFF4F4F5)
    val GreyLine = Color(0xFFE4E4E7)
    val GreyText = Color(0xFF6B6B72)
    // دلالات مالية: الأخضر = لصالحنا (مدين لنا)، الأحمر الغامق = علينا. الأسهم والنصوص تؤكد المعنى دائمًا.
    val Positive = Color(0xFF1B8A4B)
    val Negative = RedDark
    val Warning = Color(0xFFE08A00)
}

private val scheme = lightColorScheme(
    primary = Vip.Red, onPrimary = Color.White,
    primaryContainer = Vip.RedSoft, onPrimaryContainer = Vip.RedDark,
    secondary = Vip.Black, onSecondary = Color.White,
    background = Color.White, onBackground = Vip.Black,
    surface = Color.White, onSurface = Vip.Black,
    surfaceVariant = Vip.Grey, onSurfaceVariant = Vip.GreyText,
    outline = Vip.GreyLine, outlineVariant = Vip.GreyLine,
    surfaceTint = Color.Transparent,
    error = Vip.RedDark,
)

private val type = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelMedium = TextStyle(fontSize = 12.sp),
)

@Composable
fun VipTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}
