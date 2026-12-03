package dev.caraalink.settings

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import dev.caraalink.ui.AdvancedSettingsScreen
import dev.caraalink.ui.theme.AaBridgeTheme

/** Compatibility activity wrapper rendering the Jetpack Compose [AdvancedSettingsScreen]. */
class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            AaBridgeTheme {
                AdvancedSettingsScreen(onBack = { finish() })
            }
        }
    }
}
