package pl.agh.meditracker.feature.account

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pl.agh.meditracker.R
import pl.agh.meditracker.data.account.AccountState
import pl.agh.meditracker.feature.onboarding.OnboardingLayout
import pl.agh.meditracker.ui.components.DesignIcon
import pl.agh.meditracker.ui.components.PrimaryButton

@Composable
fun AccountReadyScreen(viewModel: AuthViewModel, onNext: () -> Unit) {
    val state by viewModel.accountState.collectAsState()
    val email = (state as? AccountState.ShowRecoveryCode)?.email ?: ""
    AccountReadyContent(email, onNext)
}

/** U04. Następny krok to zapisanie kodu odzyskiwania, więc przycisk mówi tylko „Dalej”. */
@Composable
fun AccountReadyContent(email: String, onNext: () -> Unit) {
    OnboardingLayout(
        title = "Konto gotowe",
        icon = R.drawable.design_check_20,
        headline = "Witaj w mediTracker",
        body = "Twój adres e-mail został potwierdzony. Został jeszcze jeden krok: zapisz kod odzyskiwania.",
    ) {
        // jedna pozycja czytnika; bez scalenia karta z samym tekstem gubi kolejność w Voice Assistant (ReadingOrder.kt w testach)
        OutlinedCard(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, shape = MaterialTheme.shapes.small) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DesignIcon(R.drawable.design_user_24, 24.dp, tint = MaterialTheme.colorScheme.primary)
                Text(email, style = MaterialTheme.typography.bodyLarge)
            }
        }
        PrimaryButton("Dalej", onNext)
    }
}
