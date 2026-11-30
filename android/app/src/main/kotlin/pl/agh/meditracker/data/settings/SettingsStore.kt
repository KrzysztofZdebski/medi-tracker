package pl.agh.meditracker.data.settings

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import pl.agh.meditracker.data.user.SyncedSettings

enum class AppTheme(val label: String) { System("Systemowy"), Light("Jasny"), Dark("Ciemny") }

data class AppSettings(
    val remindersEnabled: Boolean = false,
    val snoozeMinutes: Int = 15,
    val theme: AppTheme = AppTheme.System,
    // dostępność: tylko na tym telefonie, poza kopią zapasową (nie wchodzi do SyncedSettings)
    // null: skala czcionki z ustawień Androida
    val fontScale: Float? = null,
    val highContrast: Boolean = false,
    // dodatkowo do „Usuń animacje” z Androida: ruch jest ograniczony, gdy włączone jest któreś z dwóch
    val reduceMotion: Boolean = false,
)

// Eksport dawek do kalendarza systemowego. Tylko na tym telefonie, poza kopią zapasową.
data class CalendarSettings(
    val enabled: Boolean = false,
    // null: własny kalendarz „mediTracker” utworzony przez aplikację
    val calendarId: Long? = null,
    // leki, których dawek nie pokazujemy w kalendarzu (domyślnie każdy lek jest pokazywany)
    val excluded: Set<String> = emptySet(),
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private fun read() = AppSettings(
        prefs.getBoolean("reminders_enabled", false),
        prefs.getInt("snooze_minutes", 15).takeIf { it in snoozeOptions } ?: 15,
        AppTheme.entries.find { it.name == prefs.getString("theme", null) } ?: AppTheme.System,
        prefs.getFloat("font_scale", 0f).takeIf { it in fontScaleOptions },
        prefs.getBoolean("high_contrast", false),
        prefs.getBoolean("reduce_motion", false),
    )
    private val _state = MutableStateFlow(read())
    val state: StateFlow<AppSettings> = _state

    private fun readCalendar() = CalendarSettings(
        prefs.getBoolean("calendar_enabled", false),
        prefs.getLong("calendar_id", -1L).takeIf { it >= 0 },
        prefs.getStringSet("calendar_excluded", emptySet()).orEmpty().toSet(),
    )
    private val _calendar = MutableStateFlow(readCalendar())
    val calendar: StateFlow<CalendarSettings> = _calendar

    var onboardingDone: Boolean
        get() = prefs.getBoolean("onboarding_done", false)
        set(value) = prefs.edit().putBoolean("onboarding_done", value).apply()

    val remindersFlow: Flow<Boolean> = state.map { it.remindersEnabled }.distinctUntilChanged()

    // ustawienia objęte kopią zapasową; tylko realne zmiany motywu lub drzemki
    val syncedChanges: Flow<SyncedSettings> =
        state.map { SyncedSettings(it.theme, it.snoozeMinutes) }.distinctUntilChanged().drop(1)

    // bez ruszania przypomnień
    fun applySynced(s: SyncedSettings) {
        prefs.edit().putString("theme", s.theme.name).putInt("snooze_minutes", s.snoozeMinutes).apply()
        _state.value = read()
    }

    fun resetSynced() = applySynced(SyncedSettings(AppTheme.System, 15))

    var remindersEnabled: Boolean
        get() = state.value.remindersEnabled
        set(value) {
            prefs.edit().putBoolean("reminders_enabled", value).apply()
            _state.value = read()
        }

    var snoozeMinutes: Int
        get() = state.value.snoozeMinutes
        set(value) {
            require(value in snoozeOptions)
            prefs.edit().putInt("snooze_minutes", value).apply()
            _state.value = read()
        }

    var theme: AppTheme
        get() = state.value.theme
        set(value) {
            prefs.edit().putString("theme", value.name).apply()
            _state.value = read()
        }

    var fontScale: Float?
        get() = state.value.fontScale
        set(value) {
            require(value == null || value in fontScaleOptions)
            prefs.edit().apply { if (value == null) remove("font_scale") else putFloat("font_scale", value) }.apply()
            _state.value = read()
        }

    var highContrast: Boolean
        get() = state.value.highContrast
        set(value) {
            prefs.edit().putBoolean("high_contrast", value).apply()
            _state.value = read()
        }

    var reduceMotion: Boolean
        get() = state.value.reduceMotion
        set(value) {
            prefs.edit().putBoolean("reduce_motion", value).apply()
            _state.value = read()
        }

    // request code-y ustawionych alarmów; AlarmManager nie pozwala ich wylistować, a trzeba je umieć anulować
    var scheduledAlarms: Set<String>
        get() = prefs.getStringSet("scheduled_alarms", emptySet()).orEmpty()
        set(value) = prefs.edit().putStringSet("scheduled_alarms", value).apply()

    var calendarEnabled: Boolean
        get() = calendar.value.enabled
        set(value) {
            prefs.edit().putBoolean("calendar_enabled", value).apply()
            _calendar.value = readCalendar()
        }

    var calendarId: Long?
        get() = calendar.value.calendarId
        set(value) {
            prefs.edit().apply { if (value == null) remove("calendar_id") else putLong("calendar_id", value) }.apply()
            _calendar.value = readCalendar()
        }

    fun setShownInCalendar(medicationId: String, shown: Boolean) {
        val excluded = calendar.value.excluded.let { if (shown) it - medicationId else it + medicationId }
        prefs.edit().putStringSet("calendar_excluded", excluded).apply()
        _calendar.value = readCalendar()
    }

    // mapowanie dodanych wydarzeń (JSON z CalendarSync); bez niego nie dałoby się ich później zmienić ani usunąć
    var calendarEvents: String?
        get() = prefs.getString("calendar_events", null)
        set(value) = prefs.edit().apply { if (value == null) remove("calendar_events") else putString("calendar_events", value) }.apply()

    companion object {
        val snoozeOptions = listOf(10, 15, 30, 60)
        // dopuszczalne skale czcionki w aplikacji (poza „systemową”, czyli null)
        val fontScaleOptions = listOf(0.85f, 1f, 1.15f, 1.3f, 1.5f, 1.75f, 2f)
    }
}
