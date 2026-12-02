package net.vip.accounts.ui

import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** هل طلب المستخدم تقليل الحركة (إيقاف الأنيميشن من إعدادات النظام)؟ */
@Composable
fun reduceMotion(): Boolean {
    val ctx = LocalContext.current
    return remember { try { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f } catch (e: Exception) { false } }
}

/**
 * ضوء يدور حول حافة العنصر: قوس مضيء بذيل متلاشٍ يمر على الإطار بالكامل ببطء (5 ثوانٍ للدورة).
 * يُرسم داخل حلقة الحافة فقط. عند تقليل الحركة يظهر إطار ثابت خفيف. [boost] لومضة الضغط.
 */
@Composable
fun Modifier.glowBorder(shape: RoundedCornerShape, width: Dp = 2.dp, boost: Float = 0f, enabled: Boolean = true): Modifier {
    val still = reduceMotion()
    val t = rememberInfiniteTransition(label = "glow")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(5000, easing = LinearEasing)), label = "a")
    if (!enabled) return this
    return this.drawBehind {
        val w = width.toPx()
        val r = CornerRadius(shape.topStart.toPx(size, this), shape.topStart.toPx(size, this))
        val ring = Path().apply {
            fillType = PathFillType.EvenOdd
            addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, r))
            addRoundRect(androidx.compose.ui.geometry.RoundRect(w, w, size.width - w, size.height - w, CornerRadius((r.x - w).coerceAtLeast(0f), (r.y - w).coerceAtLeast(0f))))
        }
        if (still) {
            drawPath(ring, Color.White.copy(alpha = 0.35f))
        } else {
            val head = Color(0xFFFFE3E0).copy(alpha = (0.95f + boost).coerceAtMost(1f))
            val brush = Brush.sweepGradient(
                0.00f to Color.Transparent, 0.55f to Color.Transparent,
                0.82f to Color(0xFFFF5A4E).copy(alpha = 0.55f + boost / 2), 1.00f to head,
                center = center,
            )
            clipPath(ring) { rotate(angle, center) { drawCircle(brush, radius = size.maxDimension, center = center) } }
            drawPath(ring, Color.White.copy(alpha = 0.10f))
        }
    }
}

/** زر بارز ثلاثي الأبعاد: حافة سفلية سميكة، تدرج لوني، لمعة علوية، ظل، وعند الضغط ينخفض إلى الداخل مع ومضة ضوء. */
@Composable
fun VipButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, dark: Boolean = false, glow: Boolean = true, height: Dp = 54.dp) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val depth = 5.dp
    val dy by animateDpAsState(if (pressed) depth - 1.dp else 0.dp, tween(90), label = "press")
    val boost by animateFloatAsState(if (pressed) 0.3f else 0f, tween(120), label = "boost")
    val shape = RoundedCornerShape(16.dp)
    val top = if (dark) Color(0xFF3A3A3F) else Color(0xFFEF4A3E)
    val mid = if (dark) Color(0xFF17171A) else Vip.Red
    val edge = if (dark) Color(0xFF000000) else Color(0xFF8E0F0A)
    Box(
        modifier.height(height + depth).alpha(if (enabled) 1f else 0.45f)
            .drawBehind { drawRoundRect(edge, Offset(0f, depth.toPx()), Size(size.width, size.height - depth.toPx()), CornerRadius(16.dp.toPx())) }
            .clickable(src, null, enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        Box(
            Modifier.fillMaxWidth().height(height).graphicsLayer { translationY = dy.toPx() }
                .shadow(if (pressed) 2.dp else 8.dp, shape, ambientColor = edge, spotColor = edge)
                .background(Brush.verticalGradient(listOf(top, mid)), shape)
                .border(BorderStroke(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent))), shape)
                .glowBorder(shape, 2.dp, boost, enabled = glow && enabled),
            contentAlignment = Alignment.Center,
        ) { Text(text, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium) }
    }
}

/** بطاقة بارزة: أبيض بظل ناعم وحد رفيع. */
@Composable
fun RaisedCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val base = modifier.shadow(6.dp, shape, ambientColor = Color(0x33000000), spotColor = Color(0x33000000)).background(Color.White, shape).border(1.dp, Vip.GreyLine, shape)
    Column((if (onClick != null) base.clickable(onClick = onClick) else base).padding(16.dp), content = content)
}

/** أيقونة مجسمة موحدة: بلاطة بارزة بتدرج، حافة سفلية، لمعة علوية، ورمز بالألوان الطبيعية. [glow] للأيقونات المهمة فقط. */
@Composable
fun Icon3D(glyph: String, modifier: Modifier = Modifier, sizeDp: Dp = 52.dp, glow: Boolean = false, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(sizeDp / 3.2f)
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val dy by animateDpAsState(if (pressed) 3.dp else 0.dp, tween(90), label = "p")
    val edge = Color(0xFFC9C9CF)
    val m = modifier.size(sizeDp + 4.dp).drawBehind { drawRoundRect(edge, Offset(0f, 4.dp.toPx()), Size(this.size.width, this.size.height - 4.dp.toPx()), CornerRadius(sizeDp.toPx() / 3.2f)) }
        .let { if (onClick != null) it.clickable(src, null, role = Role.Button, onClick = onClick) else it }
    Box(m) {
        Box(
            Modifier.size(sizeDp).graphicsLayer { translationY = dy.toPx() }.shadow(if (pressed) 1.dp else 6.dp, shape)
                .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFE9E9EC))), shape)
                .border(1.dp, Brush.verticalGradient(listOf(Color.White, Color(0xFFD5D5DA))), shape)
                .glowBorder(shape, 1.5.dp, enabled = glow),
            contentAlignment = Alignment.Center,
        ) { Text(glyph, style = MaterialTheme.typography.titleLarge) }
    }
}
