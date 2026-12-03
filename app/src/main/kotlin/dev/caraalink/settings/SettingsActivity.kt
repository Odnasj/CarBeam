package dev.caraalink.settings

import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import dev.caraalink.ui.AdvancedSettingsScreen
import dev.caraalink.ui.theme.CarBeamTheme
import dev.caraalink.ui.theme.rememberAppSurfaceMode
import dev.caraalink.ui.theme.rememberCarBeamDarkTheme

/** Compatibility activity wrapper rendering the Jetpack Compose [AdvancedSettingsScreen]. */
class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val surfaceMode = rememberAppSurfaceMode()
            val isDarkTheme = rememberCarBeamDarkTheme(surfaceMode)
            LaunchedEffect(isDarkTheme) {
                val barStyle = if (isDarkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    )
                }
                enableEdgeToEdge(barStyle, barStyle)
            }
            CarBeamTheme(surfaceMode = surfaceMode) {
                AdvancedSettingsScreen(onBack = { finish() })
            }
        }
    }
}
