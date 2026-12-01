package pl.agh.meditracker.feature.account

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.agh.meditracker.R
import pl.agh.meditracker.core.BusyViewModel
import pl.agh.meditracker.core.appViewModel
import pl.agh.meditracker.data.account.BackupSync
import pl.agh.meditracker.data.account.NeedsChoice
import pl.agh.meditracker.data.account.api.ApiError
import pl.agh.meditracker.data.account.api.ApiResult
import pl.agh.meditracker.ui.components.AlertTone
import pl.agh.meditracker.ui.components.AppAlert
import pl.agh.meditracker.ui.components.AppBottomSheet
import pl.agh.meditracker.ui.components.AppTextButton
import pl.agh.meditracker.ui.components.PrimaryButton
import pl.agh.meditracker.ui.components.SecondaryButton

class RestoreChoiceViewModel(private val backup: BackupSync) : BusyViewModel<ApiError>(ApiError.Server) {
    val choice = backup.pendingChoice

    /**
     * R23: "Później" chowa pytanie, ale niczego nie rozstrzyga (decisionPending zostaje, nic nie jest wysyłane); wraca przy
     * następnym starcie aplikacji. Zapisane w ViewModelu aktywności, więc ustawienia (Task 13) mogą je otworzyć
     * ponownie przez [reopen].
     */
    var postponed by mutableStateOf(false)
        private set

    fun postpone() {
        if (!busy) postponed = true
    }

    /** Nowe pytanie (kolejne logowanie) nie dziedziczy odłożenia po poprzednim. */
    fun clearPostponed() {
        postponed = false
    }

    /**
     * Pokazuje odłożone pytanie jeszcze raz (wiersz "Wybierz, które dane zachować" w ustawieniach). Gdy decyzja
     * wcześniej się nie udała (brak sieci, nieczytelna kopia), nie ma czego pokazać, więc ponawia ją; pytanie pojawia
     * się wtedy przez pendingChoice, a błąd trafia do [error].
     */
    fun reopen() {
        postponed = false
        if (backup.pendingChoice.value == null) launchOp { error = backup.afterLogin() }
    }

    /** Przy błędzie sheet zostaje otwarty, a dane na telefonie bez zmian (BackupSync odpowiada za tę gwarancję). */
    fun choose(restore: Boolean) = launchOp { error = (backup.resolve(restore) as? ApiResult.Err)?.error }
}

/**
 * Pokazuje pytanie „przywróć czy zachowaj” nad bieżącym ekranem, kiedy BackupSync ma nierozstrzygnięty wybór: zaraz po
 * logowaniu i po restarcie aplikacji z decyzją w toku (R17).
 */
@Composable
fun RestoreChoiceHost() {
    val viewModel = appViewModel { RestoreChoiceViewModel(it.backup) }
    val choice by viewModel.choice.collectAsState()
    // nowe pytanie (kolejne logowanie) nie dziedziczy odłożenia po poprzednim
    LaunchedEffect(choice == null) { if (choice == null) viewModel.clearPostponed() }
    val current = choice
    if (current != null && !viewModel.postponed) {
        RestoreChoiceSheet(current, viewModel.busy, viewModel.error, viewModel::postpone, viewModel::choose)
    }
}

/**
 * Domyślny (pierwszy) przycisk to zawsze „przywróć” albo „zacznij z pustym kontem”: nie nadpisuje niczego, czego
 * użytkownik nie wybrał wprost. „Później” (także gest i wstecz) tylko chowa pytanie: bez sieci nie może blokować aplikacji (R23).
 */
@Composable
fun RestoreChoiceSheet(choice: NeedsChoice, busy: Boolean, error: ApiError?, onLater: () -> Unit, onChoose: (restore: Boolean) -> Unit) {
    val withBackup = choice.accountHasBackup
    val explanation = when {
        choice.fromOtherAccount && withBackup ->
            "Dane na tym telefonie pochodzą z innego konta, a Twoje konto ma już kopię zapasową. Wybierz, które dane zostaną."
        choice.fromOtherAccount ->
            "Dane na tym telefonie pochodzą z innego konta, a to konto nie ma jeszcze kopii zapasowej. Możesz zacząć z pustym kontem albo przenieść te dane na to konto."
        else -> "Na tym telefonie są leki i historia, a Twoje konto ma już kopię zapasową. Wybierz, które dane zostaną."
    }
    val restoreLabel = if (withBackup) "Przywróć dane z konta" else "Zacznij z pustym kontem"
    val keepLabel = if (withBackup) "Zachowaj dane z tego telefonu" else "Przenieś dane z tego telefonu na konto"
    val restoreNote = if (withBackup) "Dane na telefonie zostaną zastąpione danymi z konta." else "Dane z tego telefonu znikną, a konto zostanie puste."
    val keepNote = if (withBackup) "Kopia na koncie zostanie zastąpiona danymi z tego telefonu." else "Dane z tego telefonu staną się kopią na koncie."
    AppBottomSheet(onLater, title = "Co zrobić z danymi?", icon = R.drawable.design_lock_24) {
        Text(explanation, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (error != null) {
            AppAlert(
                "Nie udało się",
                if (error == ApiError.UnreadableBackup) "Nie udało się odczytać kopii z konta. Dane na telefonie pozostały bez zmian."
                else "Sprawdź połączenie z internetem i spróbuj ponownie. Dane na telefonie pozostały bez zmian.",
                AlertTone.Error,
            )
        }
        PrimaryButton(restoreLabel, { onChoose(true) }, loading = busy)
        Text(restoreNote, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SecondaryButton(keepLabel, { onChoose(false) }, enabled = !busy)
        Text(keepNote, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppTextButton("Później", onLater, Modifier.align(Alignment.CenterHorizontally), enabled = !busy)
    }
}
