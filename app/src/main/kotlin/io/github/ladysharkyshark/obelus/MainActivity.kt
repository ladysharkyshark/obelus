package io.github.ladysharkyshark.obelus

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ladysharkyshark.obelus.ui.ObelusTheme
import io.github.ladysharkyshark.obelus.ui.ObelusUi

class MainActivity : ComponentActivity() {
    /** What was chosen in the menu of the app icon, until it is done. */
    private var shortcut by mutableStateOf<Shortcut?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Otherwise Android puts a gray veil behind its three buttons.
        window.isNavigationBarContrastEnforced = false
        // Not again when the activity is recreated, such as for dark mode.
        if (savedInstanceState == null) shortcut = Shortcut.from(intent)
        offerShortcuts(this)
        setContent {
            ObelusTheme {
                ObelusUi(shortcut, onShortcutDone = { shortcut = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shortcut = Shortcut.from(intent)
    }
}
