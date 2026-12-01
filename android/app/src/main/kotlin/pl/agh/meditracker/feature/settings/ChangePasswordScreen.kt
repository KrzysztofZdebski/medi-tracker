package pl.agh.meditracker.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import pl.agh.meditracker.R
import pl.agh.meditracker.core.BusyViewModel
import pl.agh.meditracker.data.account.api.ApiError
import pl.agh.meditracker.data.account.api.ApiResult
import pl.agh.meditracker.feature.account.AuthError
import pl.agh.meditracker.feature.account.AuthErrorAlert
import pl.agh.meditracker.feature.account.AuthLayout
import pl.agh.meditracker.feature.account.MIN_PASSWORD
import pl.agh.meditracker.feature.account.passwordError
import pl.agh.meditracker.feature.account.repeatError
import pl.agh.meditracker.feature.onboarding.OnboardingLayout
import pl.agh.meditracker.ui.components.AlertTone
import pl.agh.meditracker.ui.components.AppAlert
import pl.agh.meditracker.ui.components.AppTextField
import pl.agh.meditracker.ui.components.PrimaryButton
import pl.agh.meditracker.ui.components.SecondaryButton
import pl.agh.meditracker.ui.theme.MotionPresence

/** T07: zmiana hasła z poziomu "Moje konto" (spec §6.4). Hasła żyją tylko w polach i w wywołaniu repozytorium. */
class ChangePasswordViewModel(private val change: suspend (old: CharArray, new: CharArray) -> ApiResult<Unit>) : BusyViewModel<ApiError>(ApiError.Server) {
    fun change(old: CharArray, new: CharArray, onDone: () -> Unit) {
        if (busy) {
            old.fill(' ')
            new.fill(' ')
            return
        }
        launchOp {
            when (val result = change(old, new)) {
                is ApiResult.Ok -> onDone()
                is ApiResult.Err -> error = result.error
            }
        }
    }
}

@Composable
fun ChangePasswordScreen(viewModel: ChangePasswordViewModel, onBack: () -> Unit, onSaved: () -> Unit) {
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var attempted by remember { mutableStateOf(false) }
    val busy = viewModel.busy
    val tooShort = new.length < MIN_PASSWORD
    val mismatch = new != repeat
    AuthLayout("Zmień hasło", "Ustaw nowe hasło", "Podaj obecne hasło, aby potwierdzić tę zmianę.", onBack, R.drawable.design_lock_24) {
        MotionPresence(viewModel.error) { error ->
            when (error) {
                ApiError.InvalidCredentials -> AppAlert("Obecne hasło jest nieprawidłowe", "Sprawdź je i spróbuj ponownie.", AlertTone.Error)
                ApiError.Unauthorized -> AppAlert("Sesja wygasła", "Zaloguj się ponownie, aby zmienić hasło.", AlertTone.Error)
                else -> AuthErrorAlert(if (error == ApiError.Network) AuthError.Network else AuthError.Server)
            }
        }
        AppTextField(current, { current = it }, "Obecne hasło", Modifier, enabled = !busy, password = true)
        AppTextField(
            new, { new = it }, "Nowe hasło", Modifier,
            error = passwordError(attempted, new),
            enabled = !busy, password = true,
        )
        AppTextField(
            repeat, { repeat = it }, "Powtórz nowe hasło", Modifier,
            error = repeatError(attempted && !tooShort, new, repeat),
            enabled = !busy, password = true,
        )
        PrimaryButton(
            "Zapisz nowe hasło",
            {
                attempted = true
                if (current.isNotEmpty() && !tooShort && !mismatch) {
                    val old = current.toCharArray()
                    val fresh = new.toCharArray()
                    // pola czyścimy od razu po wysłaniu, także przy błędzie: hasła nie zostają w stanie ekranu
                    current = ""
                    new = ""
                    repeat = ""
                    attempted = false
                    viewModel.change(old, fresh, onSaved)
                }
            },
            enabled = !busy, loading = busy,
        )
        SecondaryButton("Anuluj", onBack, enabled = !busy)
    }
}

/** T08. */
@Composable
fun PasswordChangedContent(onBack: () -> Unit) {
    OnboardingLayout("Hasło zmienione", R.drawable.design_check_20, "Zmiana zapisana", "Hasło do Twojego konta zostało zmienione. Możesz dalej korzystać z aplikacji.") {
        PrimaryButton("Wróć do mojego konta", onBack)
    }
}
