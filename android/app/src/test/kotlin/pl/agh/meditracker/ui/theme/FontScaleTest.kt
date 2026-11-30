package pl.agh.meditracker.ui.theme

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FontScaleTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // skala widziana wewnątrz motywu dla każdej pary (skala systemu, skala aplikacji); setContent można wywołać raz na test
    private fun scalesInside(vararg cases: Pair<Float, Float?>): List<Density> {
        val results = arrayOfNulls<Density>(cases.size)
        compose.setContent {
            val density = LocalDensity.current
            cases.forEachIndexed { index, (systemScale, appScale) ->
                CompositionLocalProvider(LocalDensity provides Density(density.density, systemScale)) {
                    MediTrackerTheme(fontScale = appScale) { results[index] = LocalDensity.current }
                }
            }
        }
        compose.waitForIdle()
        return results.map { it!! }
    }

    @Test fun appFontScaleReachesLocalDensityRegardlessOfSystem() {
        val (up, down, same) = scalesInside(1f to 1.5f, 1.3f to 0.85f, 1.3f to 2f)
        assertEquals(1.5f, up.fontScale)
        assertEquals(0.85f, down.fontScale)
        assertEquals(2f, same.fontScale)
    }

    @Test fun nullKeepsSystemFontScale() {
        assertEquals(1.3f, scalesInside(1.3f to null).single().fontScale)
    }

    @Test fun pixelDensityIsLeftAlone() {
        val density = scalesInside(1f to 2f).single()
        assertEquals(compose.activity.resources.displayMetrics.density, density.density)
    }
}
