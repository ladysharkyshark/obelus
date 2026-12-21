package io.github.ladysharkyshark.obelus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.ladysharkyshark.obelus.ui.ObelusTheme
import io.github.ladysharkyshark.obelus.ui.PlayerScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ObelusTheme {
                PlayerScreen()
            }
        }
    }
}
