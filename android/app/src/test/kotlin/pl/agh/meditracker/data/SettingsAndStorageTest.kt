package pl.agh.meditracker.data

import android.app.Application
import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pl.agh.meditracker.data.notifications.NotificationController
import pl.agh.meditracker.data.settings.*
import pl.agh.meditracker.data.user.SyncedSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SettingsAndStorageTest {

    @Test fun settingsSurviveRecreationAndPublishChanges() {
        val context = RuntimeEnvironment.getApplication() as Context
        val settings = SettingsStore(context)
        settings.remindersEnabled = true
        settings.snoozeMinutes = 30
        settings.theme = AppTheme.Dark
        assertEquals(AppSettings(true, 30, AppTheme.Dark), settings.state.value)
        assertEquals(settings.state.value, SettingsStore(context).state.value)
    }

    @Test fun accessibilitySettingsSurviveRecreation() {
        val context = RuntimeEnvironment.getApplication() as Context
        assertNull(SettingsStore(context).fontScale)
        val settings = SettingsStore(context)
        settings.fontScale = 1.5f
        settings.highContrast = true
        settings.reduceMotion = true
        val expected = AppSettings(fontScale = 1.5f, highContrast = true, reduceMotion = true)
        assertEquals(expected, settings.state.value)
        assertEquals(expected, SettingsStore(context).state.value)
        settings.fontScale = null
        settings.highContrast = false
        settings.reduceMotion = false
        assertEquals(AppSettings(), SettingsStore(context).state.value)
    }

    @Test fun unknownFontScaleFallsBackToSystem() {
        val context = RuntimeEnvironment.getApplication() as Context
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putFloat("font_scale", 7f).commit()
        assertNull(SettingsStore(context).fontScale)
        assertThrows(IllegalArgumentException::class.java) { SettingsStore(context).fontScale = 3f }
    }

    @Test fun accessibilitySettingsAreNotSynced() {
        val context = RuntimeEnvironment.getApplication() as Context
        val settings = SettingsStore(context)
        val emitted = mutableListOf<SyncedSettings>()
        runBlocking {
            // Unconfined: StateFlow dostarcza zmiany synchronicznie, więc po każdym przypisaniu lista jest aktualna
            val job = launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) { settings.syncedChanges.collect { emitted += it } }
            settings.fontScale = 2f
            settings.highContrast = true
            settings.reduceMotion = true
            assertEquals(emptyList<SyncedSettings>(), emitted)
            settings.theme = AppTheme.Dark
            assertEquals(listOf(SyncedSettings(AppTheme.Dark, 15)), emitted)
            // przywrócenie z kopii zapasowej nie rusza ustawień dostępności
            settings.applySynced(SyncedSettings(AppTheme.Light, 30))
            job.cancel()
        }
        assertEquals(AppSettings(snoozeMinutes = 30, theme = AppTheme.Light, fontScale = 2f, highContrast = true, reduceMotion = true), settings.state.value)
    }

    @Test fun malformedPreferenceUsesKnownDefault() {
        val context = RuntimeEnvironment.getApplication() as Context
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("theme", "unknown").putInt("snooze_minutes", -1).commit()
        assertEquals(AppSettings(), SettingsStore(context).state.value)
    }

    @Test fun notificationControlOpensAndroidChannelSettings() {
        val context = RuntimeEnvironment.getApplication() as Context
        NotificationController(context).openSettings(channel = true)
        val intent = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, intent.action)
        assertEquals(NotificationController.CHANNEL, intent.getStringExtra(Settings.EXTRA_CHANNEL_ID))
        assertEquals(context.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }
}
