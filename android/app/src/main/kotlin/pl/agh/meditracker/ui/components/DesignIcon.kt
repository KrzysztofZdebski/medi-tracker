package pl.agh.meditracker.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp

/** Ikony z projektu mediTracker (res/drawable/design_*.xml); `description == null` oznacza ikonę ozdobną. */
@Composable
fun DesignIcon(@DrawableRes resource: Int, size: Dp, description: String? = null, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    Icon(painterResource(resource), description, modifier.size(size), tint = tint)
}
