package net.vip.accounts

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.fragment.app.FragmentActivity
import net.vip.accounts.ui.LockScreen
import net.vip.accounts.ui.VipRoot

class MainActivity : FragmentActivity() {
    private var locked by mutableStateOf(false)
    private var stoppedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as VipApp).container
        locked = container.prefs.hasPin
        setContent {
            LaunchedEffect(Unit) {
                snapshotFlow { container.secureScreen.value }.collect {
                    if (it) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
            if (locked && container.prefs.hasPin) LockScreen(container.prefs) { locked = false } else VipRoot(container)
        }
    }

    override fun onStop() { super.onStop(); stoppedAt = System.currentTimeMillis() }
    override fun onStart() {
        super.onStart()
        val c = (application as VipApp).container
        if (stoppedAt > 0 && c.prefs.hasPin && System.currentTimeMillis() - stoppedAt > 30_000) locked = true
    }
}
