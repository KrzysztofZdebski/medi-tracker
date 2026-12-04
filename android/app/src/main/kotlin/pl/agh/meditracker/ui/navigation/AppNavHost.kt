package pl.agh.meditracker.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import pl.agh.meditracker.core.MediTrackerApp
import pl.agh.meditracker.core.appViewModel
import pl.agh.meditracker.data.account.AccountState
import pl.agh.meditracker.feature.account.AccountReadyScreen
import pl.agh.meditracker.feature.account.AuthViewModel
import pl.agh.meditracker.feature.account.LoginScreen
import pl.agh.meditracker.feature.account.NewPasswordScreen
import pl.agh.meditracker.feature.account.RecoveryCodeScreen
import pl.agh.meditracker.feature.account.RegisterScreen
import pl.agh.meditracker.feature.account.ResetCodeScreen
import pl.agh.meditracker.feature.account.ResetDoneContent
import pl.agh.meditracker.feature.account.ResetEmailScreen
import pl.agh.meditracker.feature.account.ResetRecoveryScreen
import pl.agh.meditracker.feature.account.RestoreChoiceHost
import pl.agh.meditracker.feature.account.SessionExpiredContent
import pl.agh.meditracker.feature.account.VerifyEmailScreen
import pl.agh.meditracker.feature.addmedication.AddMedicationScreen
import pl.agh.meditracker.feature.medications.MedicationsScreen
import pl.agh.meditracker.feature.onboarding.OnboardingScreen
import pl.agh.meditracker.feature.today.TodayScreen
import pl.agh.meditracker.ui.components.AppBottomBar
import pl.agh.meditracker.feature.history.HistoryScreen
import pl.agh.meditracker.feature.medicationdetails.MedicationDetailsScreen
import pl.agh.meditracker.feature.settings.AccountScreen
import pl.agh.meditracker.feature.settings.ChangePasswordScreen
import pl.agh.meditracker.feature.settings.ChangePasswordViewModel
import pl.agh.meditracker.feature.settings.ConflictChoiceHost
import pl.agh.meditracker.feature.settings.PasswordChangedContent
import pl.agh.meditracker.feature.settings.SettingsScreen
import pl.agh.meditracker.feature.settings.NotificationSettingsScreen
import pl.agh.meditracker.feature.settings.AboutScreen
import pl.agh.meditracker.feature.settings.AccessibilityScreen
import pl.agh.meditracker.feature.settings.CalendarSettingsScreen
import pl.agh.meditracker.ui.theme.AppMotion

private val tabs = listOf("today", "medications", "history", "settings")

// Trasy konta leżą w grafie "auth"; dokąd wracamy po przepływie, mówi `onboarded` w AppNavHost.
private const val AUTH = "auth"
private const val REGISTER = "register"
private const val VERIFY = "verify"
private const val READY = "ready"
private const val RECOVERY_CODE = "recovery-code"
private const val LOGIN = "login"
private const val RESET_EMAIL = "reset/email"
private const val RESET_CODE = "reset/code"
private const val RESET_RECOVERY = "reset/recovery"
private const val RESET_PASSWORD = "reset/password"
private const val RESET_DONE = "reset/done"
private const val SESSION_EXPIRED = "session-expired"

// lista leków i wynik nawigacji ze szczegółów: id usuniętych leków (ArrayList<String>) w savedStateHandle listy
private const val MEDICATIONS = "medications?added={added}"
private const val REMOVED_MEDICATIONS = "removedMedications"

private fun authRoute(name: String) = "$AUTH/$name"

@Composable
fun AppNavHost(onboardingDone: Boolean, onOnboardingFinished: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route?.substringBefore('?')
    val container = (LocalContext.current.applicationContext as MediTrackerApp).container
    val motion = AppMotion.current

    // Start po zimnym starcie wg stanu konta: nieskończona rejestracja wraca tam, gdzie stanęła (spec §6.1.3).
    // SessionExpired nie wymusza U13 (spec §6.8), a pytanie przywróć / zachowaj (R17) pokazuje RestoreChoiceHost.
    val coldStart = remember {
        val authStart = when (container.account.state.value) {
            is AccountState.AwaitingVerification -> VERIFY
            is AccountState.ShowRecoveryCode -> RECOVERY_CODE
            else -> null
        }
        authStart to (if (authStart != null) AUTH else if (onboardingDone) "today" else "onboarding?step={step}")
    }
    val (authStart, startRoute) = coldStart
    // Przed końcem onboardingu przepływ konta zaczął się na O01 (albo wraca po zimnym starcie w jego trakcie) i kończy
    // onboarding; potem zaczyna się w Ustawieniach i tam wraca.
    var onboarded by rememberSaveable { mutableStateOf(onboardingDone) }

    // wszystkie ekrany grafu dzielą jeden AuthViewModel (e-mail resetu, nowy kod z resetu bez kodu)
    @Composable
    fun authViewModel(e: NavBackStackEntry): AuthViewModel {
        val owner = remember(e) { nav.getBackStackEntry(AUTH) }
        return appViewModel(owner) { AuthViewModel(it.account) { it.backup.afterLogin() } }
    }

    fun goToday() = nav.navigate("today") { popUpTo(nav.graph.id) { inclusive = true } }

    fun finishOnboarding() {
        onboarded = true
        onOnboardingFinished()
        goToday()
    }

    // Wyjście z grafu "auth" do ustawień pod spodem. Gdy ich tam nie ma (start z kodem do zapisania), idziemy do Dzisiaj zamiast do pustego stosu.
    fun leaveAuth() {
        val hasUnder = runCatching { nav.getBackStackEntry("settings") }.isSuccess
        if (hasUnder) nav.popBackStack(AUTH, inclusive = true) else goToday()
    }

    // przejście do kroku `name` z wycięciem kroku `replacing` ze stosu (Wstecz nie wraca do wypełnionego już ekranu)
    fun replaceWith(name: String, replacing: String) =
        nav.navigate(authRoute(name)) { popUpTo(authRoute(replacing)) { inclusive = true } }

    Box {
        Scaffold(
            bottomBar = {
                if (route in tabs) AppBottomBar(tabs.indexOf(route)) { nav.openTab(tabs[it]) }
            },
        ) { padding ->
            // zakładki: przenikanie; ekrany wchodzące głębiej: oś X, powrót w drugą stronę
            NavHost(
                nav, startDestination = startRoute, Modifier.padding(padding),
                enterTransition = { if (isTabSwitch()) motion.fadeThroughEnter() else motion.sharedAxisEnter(forward = true) },
                exitTransition = { if (isTabSwitch()) motion.fadeThroughExit() else motion.sharedAxisExit(forward = true) },
                popEnterTransition = { if (isTabSwitch()) motion.fadeThroughEnter() else motion.sharedAxisEnter(forward = false) },
                popExitTransition = { if (isTabSwitch()) motion.fadeThroughExit() else motion.sharedAxisExit(forward = false) },
            ) {
                composable("onboarding?step={step}", arguments = listOf(navArgument("step") { defaultValue = "welcome" })) { e ->
                    OnboardingScreen(
                        onFinished = ::finishOnboarding,
                        onCreateAccount = { nav.navigate(authRoute(REGISTER)) },
                        onLogin = { nav.navigate(authRoute(LOGIN)) },
                        startAtReminders = e.arguments?.getString("step") == "reminders",
                    )
                }
                navigation(startDestination = authRoute(authStart ?: REGISTER), route = AUTH) {
                    composable(authRoute(REGISTER)) { e ->
                        RegisterScreen(
                            authViewModel(e),
                            onBack = { nav.popBackStack() },
                            onRegistered = { nav.navigate(authRoute(VERIFY)) },
                            onLogin = { replaceWith(LOGIN, REGISTER) },
                        )
                    }
                    composable(authRoute(VERIFY)) { e ->
                        VerifyEmailScreen(
                            authViewModel(e),
                            // z U04 nie ma powrotu do wypełnionej rejestracji, a konto jest już utworzone
                            onVerified = {
                                val hasRegister = runCatching { nav.getBackStackEntry(authRoute(REGISTER)) }.isSuccess
                                replaceWith(READY, if (hasRegister) REGISTER else VERIFY)
                            },
                            onChangeEmail = { replaceWith(REGISTER, VERIFY) },
                        )
                    }
                    composable(authRoute(READY)) { e ->
                        // Wstecz z U04 prowadzi do zapisania kodu, nie z powrotem do rejestracji
                        BackHandler { replaceWith(RECOVERY_CODE, READY) }
                        AccountReadyScreen(authViewModel(e), onNext = { replaceWith(RECOVERY_CODE, READY) })
                    }
                    composable(authRoute(RECOVERY_CODE)) { e ->
                        val vm = authViewModel(e)
                        RecoveryCodeScreen(vm, onDone = {
                            when {
                                // nowy kod po resecie bez kodu: dalej U08, potem logowanie (R7)
                                vm.wipeCode != null -> replaceWith(RESET_DONE, RECOVERY_CODE)
                                !onboarded -> nav.navigate("onboarding?step=reminders") { popUpTo(nav.graph.id) { inclusive = true } }
                                else -> leaveAuth()
                            }
                        })
                    }
                    composable(authRoute(LOGIN)) { e ->
                        val vm = authViewModel(e)
                        LoginScreen(
                            vm,
                            onBack = { nav.popBackStack() },
                            // logowanie z onboardingu kończy go tak jak O02; pytanie przywróć / zachowaj wyskoczy nad Dzisiaj
                            onLoggedIn = { if (!onboarded) finishOnboarding() else leaveAuth() },
                            onForgotPassword = { nav.navigate(authRoute(RESET_EMAIL)) },
                            onCreateAccount = { replaceWith(REGISTER, LOGIN) },
                        )
                    }
                    composable(authRoute(RESET_EMAIL)) { e ->
                        val vm = authViewModel(e)
                        ResetEmailScreen(vm, vm.resetEmail, onBack = { nav.popBackStack() }, onSent = { nav.navigate(authRoute(RESET_CODE)) })
                    }
                    composable(authRoute(RESET_CODE)) { e ->
                        ResetCodeScreen(authViewModel(e), onBack = { nav.popBackStack() }, onVerified = { nav.navigate(authRoute(RESET_RECOVERY)) })
                    }
                    composable(authRoute(RESET_RECOVERY)) { e ->
                        ResetRecoveryScreen(
                            authViewModel(e), onBack = { nav.popBackStack() },
                            onCodeAccepted = { nav.navigate(authRoute(RESET_PASSWORD)) },
                            onNoCode = { nav.navigate(authRoute(RESET_PASSWORD)) },
                        )
                    }
                    composable(authRoute(RESET_PASSWORD)) { e ->
                        NewPasswordScreen(authViewModel(e), onBack = { nav.popBackStack() }, onSaved = { showCode ->
                            replaceWith(if (showCode) RECOVERY_CODE else RESET_DONE, RESET_EMAIL)
                        })
                    }
                    composable(authRoute(RESET_DONE)) { e ->
                        val vm = authViewModel(e)
                        ResetDoneContent(onLogin = {
                            vm.finishReset()
                            replaceWith(LOGIN, LOGIN)
                        })
                    }
                    // U13: bez wyzwalacza na starcie; wiersz w ustawieniach (Task 13) otwiera tę trasę
                    composable(authRoute(SESSION_EXPIRED)) {
                        SessionExpiredContent(onBack = { nav.popBackStack() }, onLogin = { replaceWith(LOGIN, SESSION_EXPIRED) })
                    }
                }
                composable("today") {
                    TodayScreen(
                        onAddMedication = { nav.navigate("add") },
                        onOpenHistory = { nav.openTab("history") },
                        onNotifications = { nav.navigate("notifications") },
                        onOpenMedication = { nav.navigate("medication/$it") },
                    )
                }
                composable(MEDICATIONS) { e ->
                    val removed by e.savedStateHandle.getStateFlow<ArrayList<String>?>(REMOVED_MEDICATIONS, null).collectAsState()
                    MedicationsScreen(
                        justAdded = e.arguments?.getString("added") == "true",
                        onAddMedication = { nav.navigate("add") },
                        onOpenToday = { nav.openTab("today") },
                        onOpenMedication = { nav.navigate("medication/$it") },
                        onNotifications = { nav.navigate("notifications") },
                        removedInDetails = removed,
                        // null zamiast remove(): remove() nie aktualizuje już zebranego getStateFlow
                        onRemovedShown = { e.savedStateHandle.set<ArrayList<String>?>(REMOVED_MEDICATIONS, null) },
                    )
                }
                composable("add") {
                    AddMedicationScreen(
                        onClose = { nav.popBackStack() },
                        onSaved = {
                            nav.navigate("medications?added=true") { popUpTo("today") }
                        },
                    )
                }
                composable("medication/{id}") { e ->
                    val id = e.arguments?.getString("id").orEmpty()
                    MedicationDetailsScreen(id, onBack = { nav.popBackStack() }, onEdit = { schedule ->
                        nav.navigate("edit/$id?schedule=$schedule")
                    }, onRemoved = { removedId ->
                        // szczegóły otwarte z listy wracają do niej; otwarte z Dzisiaj przechodzą na zakładkę Leki
                        val fromList = runCatching { nav.getBackStackEntry(MEDICATIONS) }.isSuccess
                        if (fromList) nav.popBackStack(MEDICATIONS, inclusive = false) else nav.openTab("medications")
                        nav.currentBackStackEntry?.savedStateHandle?.set(REMOVED_MEDICATIONS, arrayListOf(removedId))
                    })
                }
                composable("edit/{id}?schedule={schedule}") { e ->
                    AddMedicationScreen(
                        onClose = { nav.popBackStack() }, onSaved = { nav.popBackStack() },
                        medicationId = e.arguments?.getString("id"), editSchedule = e.arguments?.getString("schedule") == "true",
                    )
                }
                composable("history") { HistoryScreen(onOpenToday = { nav.openTab("today") }, onNotifications = { nav.navigate("notifications") }) }
                composable("settings") {
                    SettingsScreen(
                        onAccount = { state ->
                            nav.navigate(
                                when (state) {
                                    is AccountState.LoggedIn -> "account"
                                    is AccountState.SessionExpired -> authRoute(SESSION_EXPIRED)
                                    else -> authRoute(LOGIN)
                                },
                            )
                        },
                        onNotifications = { nav.navigate("notifications") },
                        onCalendar = { nav.navigate("calendar") },
                        onAccessibility = { nav.navigate("accessibility") },
                        onAbout = { nav.navigate("about") },
                    )
                }
                composable("account") {
                    AccountScreen(
                        onBack = { nav.popBackStack() },
                        onChangePassword = { nav.navigate("account/password") },
                        // po wylogowaniu i usunięciu konta wiersz w ustawieniach pokazuje już "Zaloguj się lub utwórz konto"
                        onSignedOut = { nav.popBackStack("settings", inclusive = false) },
                    )
                }
                composable("account/password") {
                    ChangePasswordScreen(
                        appViewModel { ChangePasswordViewModel(it.account::changePassword) },
                        onBack = { nav.popBackStack() },
                        onSaved = { nav.navigate("account/password/done") { popUpTo("account/password") { inclusive = true } } },
                    )
                }
                composable("account/password/done") {
                    val backToAccount = { nav.popBackStack("account", inclusive = false); Unit }
                    BackHandler(onBack = backToAccount)
                    PasswordChangedContent(backToAccount)
                }
                composable("notifications") { NotificationSettingsScreen(onBack = { nav.popBackStack() }, onOpenSettings = { nav.openTab("settings") }) }
                composable("about") { AboutScreen(onBack = { nav.popBackStack() }) }
                composable("calendar") { CalendarSettingsScreen(onBack = { nav.popBackStack() }) }
                composable("accessibility") { AccessibilityScreen(onBack = { nav.popBackStack() }) }
            }
        }
        RestoreChoiceHost()
        ConflictChoiceHost()
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch() =
    initialState.destination.route?.substringBefore('?') in tabs && targetState.destination.route?.substringBefore('?') in tabs

private fun NavHostController.openTab(tab: String) {
    // bieżąca zakładka: nic. navigate z launchSingleTop podmieniłby wpis i wyczyścił ViewModel ekranu, który zostaje
    // na wierzchu ze starym stanem (np. „Przyjmij” zapisywało dawkę, a Dzisiaj się nie odświeżało)
    if (currentDestination?.route?.substringBefore('?') == tab) return
    if (tab == "today") {
        if (!popBackStack("today", inclusive = false)) navigate("today") { launchSingleTop = true }
        return
    }
    navigate(if (tab == "medications") "medications?added=false" else tab) {
        popUpTo("today")
        launchSingleTop = true
    }
}
