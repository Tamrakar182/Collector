package np.com.manjultamrakar.collector.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import np.com.manjultamrakar.collector.model.ShapeKind

@Composable
fun MorphIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tonal: Boolean = false, enabled: Boolean = true) {
    if (tonal) {
        FilledTonalIconButton(onClick, IconButtonDefaults.shapes(), modifier, enabled) { Icon(icon, label) }
    } else {
        IconButton(onClick, IconButtonDefaults.shapes(), modifier, enabled) { Icon(icon, label) }
    }
}

@Composable
fun <T> Choice(options: List<T>, chosen: T, label: (T) -> String, onChoose: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, option ->
            ToggleButton(
                checked = option == chosen,
                onCheckedChange = { onChoose(option) },
                modifier = Modifier.semantics { role = Role.RadioButton },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) { Text(label(option), maxLines = 1) }
        }
    }
}

@Composable
fun ThemePicker(chosen: String, onChoose: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (theme in CuratedThemes) {
            val on = theme.id == chosen
            val scheme = schemeFor(theme.id)
            val source = remember { MutableInteractionSource() }
            Box(
                Modifier.size(60.dp)
                    .clip(morphingShape(MaterialShapes.Circle, MaterialShapes.Cookie9Sided, on))
                    .background(theme.seed)
                    .clickable(source, null, role = Role.RadioButton) { onChoose(theme.id) }
                    .semantics { contentDescription = theme.label; selected = on },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(30.dp).clip(MaterialShapes.Circle.toShape()).background(scheme.primaryContainer), contentAlignment = Alignment.Center) {
                    if (on) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = scheme.onPrimaryContainer)
                }
            }
        }
    }
}

@Composable
fun CoverShapePicker(chosen: ShapeKind, onChoose: (ShapeKind) -> Unit, modifier: Modifier = Modifier, size: Dp = 52.dp) {
    ShapeGrid(CoverKinds, chosen, rows = 3, cell = size, modifier) { shape ->
        val on = shape == chosen
        val colors = MaterialTheme.colorScheme
        Box(
            Modifier.size(size).clip(shape.polygon.toShape())
                .background(if (on) colors.primary else colors.secondaryContainer)
                .clickable(role = Role.RadioButton) { onChoose(shape) }
                .semantics { contentDescription = shape.spoken(); selected = on },
            contentAlignment = Alignment.Center,
        ) { if (on) Icon(Icons.Rounded.Check, null, tint = colors.onPrimary) }
    }
}

@Composable
fun <T> ShapeGrid(options: List<T>, chosen: T?, rows: Int, cell: Dp, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val at = options.indexOf(chosen).coerceAtLeast(0)
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = (at / rows - 2).coerceAtLeast(0) * rows)
    LazyHorizontalGrid(
        GridCells.Fixed(rows), modifier.fillMaxWidth().height(cell * rows + GridGap * (rows - 1)), grid,
        horizontalArrangement = Arrangement.spacedBy(GridGap), verticalArrangement = Arrangement.spacedBy(GridGap),
    ) { items(options) { content(it) } }
}

private val GridGap = 8.dp

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(top = 20.dp, bottom = 10.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun ValueSlider(
    value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    range: ClosedFloatingPointRange<Float> = 0f..1f, onDone: (() -> Unit)? = null,
) {
    val state = remember(range) { SliderState(value, trackRange = range) }
    state.value = value
    Slider(state, onChange, modifier, enabled, onDone)
}
