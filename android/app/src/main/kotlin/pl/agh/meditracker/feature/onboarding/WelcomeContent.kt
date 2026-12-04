package pl.agh.meditracker.feature.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pl.agh.meditracker.R
import pl.agh.meditracker.ui.components.AppTextButton
import pl.agh.meditracker.ui.components.DesignIcon
import pl.agh.meditracker.ui.components.PrimaryButton
import pl.agh.meditracker.ui.components.SecondaryButton

private val features = listOf(
    R.drawable.design_barcode_44 to "Dodaj lek jednym skanem",
    R.drawable.design_bell_24 to "Pamiętaj o każdej dawce",
    R.drawable.design_smartphone_24 to "Dane zostają na Twoim telefonie",
)

@Composable
fun WelcomeContent(onCreateAccount: () -> Unit, onLogin: () -> Unit, onSkip: () -> Unit) {
    OnboardingLayout(
        title = "mediTracker",
        icon = R.drawable.design_pill_44,
        headline = "Twoje leki.\nSpokojniejszy dzień.",
        body = "Zaplanuj przyjmowanie leków, pilnuj zapasu i miej swój dziennik zawsze pod ręką.",
    ) {
        Spacer(Modifier.height(8.dp))
        // jedna pozycja czytnika; bez scalenia karta z samym tekstem gubi kolejność w Voice Assistant (ReadingOrder.kt w testach)
        OutlinedCard(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                features.forEach { (icon, text) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        DesignIcon(icon, 24.dp, tint = MaterialTheme.colorScheme.primary)
                        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        PrimaryButton("Utwórz konto", onClick = onCreateAccount)
        SecondaryButton("Zaloguj się", onClick = onLogin)
        AppTextButton("Kontynuuj bez konta", onClick = onSkip, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}
