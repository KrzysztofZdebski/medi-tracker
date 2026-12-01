package pl.agh.meditracker

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.ui.test.junit4.ComposeTestRule
import java.io.File

/** Zrzut ostatniego okna (ekran albo arkusz nad nim) do build/reports/design-screens/[name].png. */
fun ComposeTestRule.screenshot(name: String) {
    // captureToImage wymusza PixelCopy, którego Robolectric nie obsługuje, więc widok rysuje się wprost do bitmapy
    lateinit var image: Bitmap
    runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last()
        image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(image))
    }
    val directory = File("build/reports/design-screens").apply { mkdirs() }
    File(directory, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
