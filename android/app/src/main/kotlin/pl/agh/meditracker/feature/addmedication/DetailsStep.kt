package pl.agh.meditracker.feature.addmedication

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import pl.agh.meditracker.R
import pl.agh.meditracker.model.DoseUnit
import pl.agh.meditracker.model.MedicationKind
import pl.agh.meditracker.ui.components.AlertTone
import pl.agh.meditracker.ui.components.AppAlert
import pl.agh.meditracker.ui.components.AppTextField
import pl.agh.meditracker.ui.components.ChoiceChip
import pl.agh.meditracker.ui.components.PrimaryButton
import pl.agh.meditracker.ui.components.SecondaryButton
import pl.agh.meditracker.ui.theme.MotionVisibility

@Composable
fun DetailsStep(state: AddMedicationUiState, viewModel: AddMedicationViewModel) {
    var unitPicker by rememberSaveable { mutableStateOf(false) }
    val errors = state.detailsErrors
    val supplement = state.kind == MedicationKind.Supplement
    StepColumn {
        MotionVisibility(state.showDetailsErrors) {
            AppAlert("Popraw zaznaczone pola", "Wprowadzone dane zostały zachowane.", AlertTone.Error)
        }
        MotionVisibility(!state.showDetailsErrors && state.notFound) {
            AppAlert("Nie znaleziono produktu", "Uzupełnij dane ręcznie.", AlertTone.Info)
        }
        Caption(if (state.editingId != null) "Zmiana danych nie zmienia historii przyjęć." else "Pola oznaczone * są wymagane")
        Caption("Rodzaj produktu")
        // wybór jednej z dwóch opcji: rola i stan zaznaczenia czyta czytnik ekranu, nie tylko kolor
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip("Lek", !supplement, { viewModel.selectKind(MedicationKind.Drug) }, Modifier.weight(1f))
            ChoiceChip("Suplement", supplement, { viewModel.selectKind(MedicationKind.Supplement) }, Modifier.weight(1f))
        }
        AppTextField(state.name, { viewModel.updateDetails(name = it) }, if (supplement) "Nazwa suplementu *" else "Nazwa leku *", error = errors?.name, tall = state.editingId != null)
        AppTextField(state.strength, { viewModel.updateDetails(strength = it) }, if (supplement) "Moc · opcjonalnie" else "Moc *", error = errors?.strength, tall = state.editingId != null)
        AppTextField(
            value = state.unit.pickerLabel,
            onValueChange = {},
            label = "Postać i jednostka *",
            onClick = { unitPicker = true },
            trailingIcon = R.drawable.design_chevron_down_24,
            tall = state.editingId != null,
        )
        AppTextField(state.manufacturer, { viewModel.updateDetails(manufacturer = it) }, "Producent · opcjonalnie", tall = state.editingId != null)
        AppTextField(
            value = state.ean,
            onValueChange = { viewModel.updateDetails(ean = it) },
            label = "EAN · opcjonalnie",
            error = errors?.ean,
            keyboardType = KeyboardType.Number,
            tall = state.editingId != null,
        )
        if (state.editingId == null) AppTextField(state.packageSize, { viewModel.updateDetails(packageSize = it) }, "Wielkość opakowania · opcjonalnie")
        if (state.showDetailsErrors) {
            PrimaryButton("Popraw dane", viewModel::submitDetails)
        } else {
            PrimaryButton(if (state.editingId != null) "Zapisz zmiany" else "Dalej · dawkowanie", viewModel::submitDetails)
            SecondaryButton("Anuluj", viewModel::back)
        }
    }
    if (unitPicker) {
        OptionSheet(
            title = "Postać i jednostka",
            options = DoseUnit.entries.map { it.pickerLabel },
            selected = state.unit.ordinal,
            onSelect = { viewModel.selectUnit(DoseUnit.entries[it]) },
            onDismiss = { unitPicker = false },
        )
    }
}
