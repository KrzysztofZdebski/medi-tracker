package pl.agh.meditracker.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import pl.agh.meditracker.ui.theme.AppMotion
import pl.agh.meditracker.ui.theme.MotionDuration
import pl.agh.meditracker.ui.theme.MotionEasing
import pl.agh.meditracker.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        // tytuł ekranu jest nagłówkiem, więc TalkBack pozwala przeskakiwać do niego gestem nawigacji po nagłówkach
        title = { Text(title, Modifier.semantics { heading() }, style = if (onBack == null && onClose == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        expandedHeight = 72.dp,
        modifier = modifier,
        navigationIcon = {
            when {
                onBack != null -> IconButton(onClick = onBack) {
                    DesignIcon(R.drawable.design_back_24, 24.dp, "Wstecz", tint = MaterialTheme.colorScheme.primary)
                }
                onClose != null -> IconButton(onClick = onClose) {
                    DesignIcon(R.drawable.design_x_24, 24.dp, "Zamknij")
                }
            }
        },
        actions = actions,
        windowInsets = WindowInsets(0),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.background,
        ),
    )
}

/** Ekran z paskiem tytułu i przewijaną kolumną treści. */
@Composable
fun ScreenColumn(
    title: String,
    onBack: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AppTopBar(title, onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable
fun NotificationsAction(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        DesignIcon(R.drawable.design_bell_24, 24.dp, "Powiadomienia", tint = MaterialTheme.colorScheme.primary)
    }
}

private val bottomItems = listOf(
    "Dzisiaj" to R.drawable.design_home_24,
    "Leki" to R.drawable.design_pill_24,
    "Historia" to R.drawable.design_history_24,
    "Ustawienia" to R.drawable.design_settings_24,
)

@Composable
fun AppBottomBar(selectedIndex: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    NavigationBar(modifier = modifier, containerColor = colors.surfaceContainer) {
        bottomItems.forEachIndexed { index, (label, icon) ->
            NavigationBarItem(
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
                // ikona ozdobna: element ma podpis (label), a stan „wybrane” ustawia NavigationBarItem
                icon = { DesignIcon(icon, 24.dp) },
                // Podpis rośnie z czcionką systemu najwyżej do 130%: przy 200% „Ustawienia” łamało się i wychodziło
                // poza pasek. TalkBack i tak czyta pełną nazwę, a pozostały tekst aplikacji skaluje się bez limitu.
                label = {
                    val density = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f))) {
                        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                    }
                },
                // pozostałe kolory (podpis, niewybrane ikony) to wartości domyślne Material 3
                colors = NavigationBarItemDefaults.colors(selectedIconColor = colors.onPrimaryContainer, indicatorColor = colors.primaryContainer),
            )
        }
    }
}

@Composable
fun AppSnackbar(data: SnackbarData, modifier: Modifier = Modifier) {
    Snackbar(
        snackbarData = data,
        modifier = modifier.padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.small,
        containerColor = MaterialTheme.colorScheme.onSurface,
        contentColor = MaterialTheme.colorScheme.surface,
        actionColor = MaterialTheme.colorScheme.primaryContainer,
        dismissActionContentColor = MaterialTheme.colorScheme.surface,
    )
}

@Composable
fun AppSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState, modifier) { AppSnackbar(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBottomSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    @DrawableRes icon: Int? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                // treść arkusza zmienia się w miejscu (np. Dzisiaj: potwierdzenie → odroczenie), wysokość dopasowuje się płynnie
                .animateContentSize(AppMotion.current.spec(MotionDuration.Medium, MotionEasing.Emphasized))
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (icon != null) IconBadge(icon, size = 56.dp)
            if (title != null) Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}
