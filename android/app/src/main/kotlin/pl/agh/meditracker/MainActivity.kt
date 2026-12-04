package pl.agh.meditracker

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.SideEffect
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import pl.agh.meditracker.core.MediTrackerApp
import pl.agh.meditracker.ui.navigation.AppNavHost
import pl.agh.meditracker.ui.theme.MediTrackerTheme
import java.util.Locale

// otwiera aplikację tak jak ikona z ekranu głównego (powiadomienie o dawce, widżet)
fun launcherIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
    .setAction(Intent.ACTION_MAIN)
    .addCategory(Intent.CATEGORY_LAUNCHER)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

class MainActivity : ComponentActivity() {
    // Aplikacja jest tylko po polsku, więc teksty bibliotek (role i stany dla czytnika ekranu w Compose, np. „Karta”,
    // „Przełącznik”, „Zaznaczone”) też mają być po polsku, nawet gdy pierwszym językiem telefonu jest inny.
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        applyOverrideConfiguration(Configuration().apply { setLocale(Locale.forLanguageTag("pl")) })
    }

    override fun onResume() {
        super.onResume()
        // zgody mogły się zmienić w ustawieniach Androida
        (application as MediTrackerApp).container.reminders.refresh()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val light = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(light, light)
        val settings = (application as MediTrackerApp).container.settings
        setContent {
            val preferences by settings.state.collectAsStateWithLifecycle()
            MediTrackerTheme(preferences.theme, highContrast = preferences.highContrast, fontScale = preferences.fontScale, appReducedMotion = preferences.reduceMotion) {
                val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                SideEffect {
                    val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else light
                    enableEdgeToEdge(style, style)
                }
                AppNavHost(settings.onboardingDone) { settings.onboardingDone = true }
            }
        }
    }
}
