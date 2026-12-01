package pl.agh.meditracker.feature.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.agh.meditracker.BuildConfig
import pl.agh.meditracker.R
import pl.agh.meditracker.core.MediTrackerApp
import pl.agh.meditracker.data.account.AccountState
import pl.agh.meditracker.data.notifications.NotificationAccess
import pl.agh.meditracker.data.notifications.NotificationController
import pl.agh.meditracker.data.settings.*
import pl.agh.meditracker.feature.addmedication.OptionSheet
import pl.agh.meditracker.ui.components.*
import pl.agh.meditracker.feature.addmedication.Caption

@Composable
fun rememberNotificationAccess(refreshKey: Any? = null): NotificationAccess {
    val context = LocalContext.current
    val controller = remember(context) { NotificationController(context) }
    var access by remember { mutableStateOf(controller.access()) }
    LaunchedEffect(refreshKey) { access = controller.access() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = controller.access() }
    return access
}

@Composable
fun SettingsScreen(onAccount: (AccountState) -> Unit, onNotifications: () -> Unit, onCalendar: () -> Unit, onAccessibility: () -> Unit, onAbout: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as MediTrackerApp).container
    val settings = container.settings
    val preferences by settings.state.collectAsStateWithLifecycle()
    val calendar by settings.calendar.collectAsStateWithLifecycle()
    val accountState by container.account.state.collectAsStateWithLifecycle()
    val access = rememberNotificationAccess()
    SettingsContent(preferences, access, BuildConfig.VERSION_NAME, accountState, { onAccount(accountState) }, onNotifications,
        onSound = { NotificationController(context).openSettings(channel = true) },
        onAbout = onAbout, onSnooze = { settings.snoozeMinutes = it }, onTheme = { settings.theme = it },
        calendarEnabled = calendar.enabled, onCalendar = onCalendar, onAccessibility = onAccessibility,
        banner = { SyncConflictBanner(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) })
}

@Composable
fun SettingsContent(
    preferences: AppSettings, access: NotificationAccess, version: String,
    accountState: AccountState, onAccount: () -> Unit,
    onNotifications: () -> Unit, onSound: () -> Unit, onAbout: () -> Unit,
    onSnooze: (Int) -> Unit, onTheme: (AppTheme) -> Unit,
    calendarEnabled: Boolean = false, onCalendar: () -> Unit = {}, onAccessibility: () -> Unit = {},
    banner: @Composable () -> Unit = {},
) {
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(colors.background)) {
        AppTopBar("Ustawienia", actions = { NotificationsAction(onNotifications) })
        banner()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Caption("Dostosuj aplikację do siebie")
            SettingsCard {
                when (accountState) {
                    is AccountState.LoggedIn -> SettingRow(R.drawable.design_user_24, "Moje konto", accountState.email, onAccount)
                    is AccountState.SessionExpired -> SettingRow(R.drawable.design_user_24, "Moje konto", "Sesja wygasła — zaloguj się", onAccount)
                    else -> SettingRow(R.drawable.design_user_24, "Zaloguj się lub utwórz konto", "Kopia leków i historii na Twoim koncie", onAccount)
                }
            }
            Text("Przypomnienia", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = colors.onBackground)
            SettingsCard {
                SettingRow(R.drawable.design_bell_24, "Powiadomienia", when { !access.allowed -> "Zablokowane w Androidzie"; preferences.remindersEnabled -> "Włączone"; else -> "Wyłączone" }, onNotifications)
                SettingRow(R.drawable.design_clock_24, "Przypomnij później", "Domyślnie ${preferences.snoozeMinutes} minut", { sheet = "snooze" })
                SettingRow(R.drawable.design_volume_24, "Dźwięk i wibracje", access.soundSummary, onSound)
                SettingRow(R.drawable.design_calendar_days_24, "Kalendarz", if (calendarEnabled) "Dawki w kalendarzu telefonu" else "Wyłączony", onCalendar)
            }
            Text("Wygląd", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = colors.onBackground)
            SettingsCard {
                SettingRow(R.drawable.design_moon_24, "Motyw aplikacji", preferences.theme.label, { sheet = "theme" })
                SettingRow(R.drawable.design_accessibility_24, "Dostępność", accessibilitySummary(preferences), onAccessibility)
            }
            Text("O aplikacji", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = colors.onBackground)
            SettingsCard { SettingRow(R.drawable.design_info_24, "Informacje o aplikacji", "mediTracker · wersja $version", onAbout) }
            Caption("Leki i historia są zapisane lokalnie na tym urządzeniu.")
        }
    }
    when (sheet) {
        // wybór działa od razu po dotknięciu opcji; zamknięcie arkusza niczego nie zmienia
        "snooze" -> OptionSheet("Domyślne odroczenie", SettingsStore.snoozeOptions.map { "$it minut" }, SettingsStore.snoozeOptions.indexOf(preferences.snoozeMinutes),
            { onSnooze(SettingsStore.snoozeOptions[it]) }, { sheet = null })
        "theme" -> OptionSheet("Motyw aplikacji", AppTheme.entries.map { it.label }, preferences.theme.ordinal, { onTheme(AppTheme.entries[it]) }, { sheet = null })
    }
}

@Composable
internal fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth(), content = content)
}

@Composable
private fun SettingRow(@DrawableRes icon: Int, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    // wiersz to jeden przycisk (Surface z onClick scala tytuł i opis); ikony i strzałka są ozdobne
    Surface(onClick, Modifier.semantics { role = Role.Button }, color = colors.surface) {
        Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = 12.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DesignIcon(icon, 24.dp, tint = colors.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            DesignIcon(R.drawable.design_chevron_20, 20.dp, tint = colors.onSurfaceVariant)
        }
    }
}
