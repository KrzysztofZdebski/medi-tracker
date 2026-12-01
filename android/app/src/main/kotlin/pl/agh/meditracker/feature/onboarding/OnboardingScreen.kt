package pl.agh.meditracker.feature.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import pl.agh.meditracker.core.MediTrackerApp
import pl.agh.meditracker.ui.components.IconBadge
import pl.agh.meditracker.ui.components.ScreenColumn

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    onCreateAccount: () -> Unit,
    onLogin: () -> Unit,
    // po rejestracji z O01 wracamy prosto do O02
    startAtReminders: Boolean = false,
) {
    val settings = (LocalContext.current.applicationContext as MediTrackerApp).container.settings
    var reminders by rememberSaveable { mutableStateOf(startAtReminders) }
    fun finish(remindersEnabled: Boolean) {
        settings.remindersEnabled = remindersEnabled
        onFinished()
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), ::finish)
    if (!reminders) {
        WelcomeContent(onCreateAccount = onCreateAccount, onLogin = onLogin, onSkip = { reminders = true })
    } else {
        BackHandler { reminders = false }
        RemindersContent(
            onBack = { reminders = false },
            onEnable = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                else finish(true)
            },
            onSkip = { finish(false) },
        )
    }
}

@Composable
internal fun OnboardingLayout(
    title: String,
    @DrawableRes icon: Int,
    headline: String,
    body: String,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ScreenColumn(title, onBack, PaddingValues(horizontal = 20.dp, vertical = 24.dp)) {
        Spacer(Modifier.height(32.dp))
        IconBadge(icon, Modifier.clip(MaterialTheme.shapes.large), size = 88.dp)
        Text(headline, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurface)
        Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}
