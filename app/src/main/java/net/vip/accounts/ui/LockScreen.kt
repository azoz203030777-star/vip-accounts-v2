package net.vip.accounts.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import net.vip.accounts.R
import net.vip.accounts.data.Prefs

@Composable
fun LockScreen(prefs: Prefs, onUnlocked: () -> Unit) = VipTheme {
    val ctx = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }

    fun bio() {
        val a = ctx as? FragmentActivity ?: return
        if (BiometricManager.from(a).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) != BiometricManager.BIOMETRIC_SUCCESS) return
        val p = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { onUnlocked() }
        })
        p.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("فتح برنامج VIP").setNegativeButtonText("استخدام الرمز").build())
    }
    LaunchedEffect(Unit) { if (prefs.biometric) bio() }

    fun press(d: String) {
        if (pin.length >= 8) return
        pin += d; msg = null
    }
    fun submit() {
        val r = prefs.checkPin(pin)
        if (r == null) onUnlocked() else { msg = r; pin = "" }
    }

    Column(Modifier.fillMaxSize().background(Color.White).padding(24.dp).systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Image(painterResource(R.drawable.vip_logo), null, Modifier.height(90.dp))
        Spacer(Modifier.height(16.dp))
        Text("أدخل رمز القفل", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(20.dp)) {
            repeat(pin.length) { Box(Modifier.size(14.dp).background(Vip.Red, CircleShape)) }
        }
        Text(msg ?: " ", color = Vip.Negative, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(16.dp))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓")
            keys.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    row.forEach { k ->
                        Box(Modifier.size(72.dp).background(if (k == "✓") Vip.Red else Vip.Grey, CircleShape).clickable {
                            when (k) { "⌫" -> pin = pin.dropLast(1); "✓" -> if (pin.length >= 4) submit(); else -> press(k) }
                        }, contentAlignment = Alignment.Center) { Text(k, style = MaterialTheme.typography.titleLarge, color = if (k == "✓") Color.White else Vip.Black) }
                    }
                }
            }
        }
        if (prefs.biometric) TextButton({ bio() }) { Text("فتح بالبصمة", color = Vip.Black) }
    }
}
