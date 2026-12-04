package pl.agh.meditracker.feature.addmedication

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import pl.agh.meditracker.R
import pl.agh.meditracker.feature.scanner.scanBarcode
import pl.agh.meditracker.ui.components.DesignIcon
import pl.agh.meditracker.ui.components.IconBadge
import pl.agh.meditracker.ui.components.PrimaryButton
import pl.agh.meditracker.ui.components.SecondaryButton

@Composable
fun MethodStep(viewModel: AddMedicationViewModel) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    StepColumn {
        Caption("Wybierz sposób dodania")
        IconBadge(R.drawable.design_barcode_44, size = 88.dp, modifier = Modifier.padding(top = 8.dp))
        Text("Szybciej z kodem", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text(
            "Zeskanuj kod kreskowy EAN z opakowania, aby wyszukać dane leku lub suplementu.",
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurfaceVariant,
        )
        // jedna pozycja czytnika; bez scalenia karta z samym tekstem gubi kolejność w Voice Assistant (ReadingOrder.kt w testach)
        Surface(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, shape = MaterialTheme.shapes.medium, color = colors.primaryContainer) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Polecany sposób", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                // ozdobna: ten sam sposób opisuje tekst pod spodem
                DesignIcon(R.drawable.design_barcode_44, 36.dp, tint = colors.primary)
                Text("Zeskanuj kod kreskowy", style = MaterialTheme.typography.titleLarge)
                Text("Sprawdź dane przed zapisaniem.", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
            }
        }
        PrimaryButton("Zeskanuj kod kreskowy", { scanBarcode(context, viewModel::lookup, viewModel::enterEan) })
        SecondaryButton("Dodaj ręcznie", viewModel::addManually)
    }
}
