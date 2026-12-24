package com.tamrakar.collector.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tamrakar.collector.app.LocalGraph
import com.tamrakar.collector.design.SectionLabel
import com.tamrakar.collector.imaging.PixelImage
import com.tamrakar.collector.imaging.StickerStyler
import com.tamrakar.collector.model.StickerFinish
import com.tamrakar.collector.model.StickerStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

private class Look(val name: String, val style: StickerStyle)

private val Looks = listOf(
    Look("Original", StickerStyle()),
    Look("Outline", CutoutState.DefaultStyle),
    Look("Shadow", StickerStyle(shadow = .7f)),
    Look("Polaroid", StickerStyle(StickerFinish.POLAROID, 0xFFFFD166, shadow = .35f)),
    Look("Stamp", StickerStyle(StickerFinish.STAMP, 0xFFA8DADC, shadow = .35f)),
    Look("Holographic", StickerStyle(StickerFinish.HOLO, width = .6f, shadow = .35f)),
    Look("Pattern", StickerStyle(StickerFinish.PATTERN, 0xFFE5484D, .6f, .35f)),
    Look("Halftone", StickerStyle(StickerFinish.HALFTONE)),
    Look("Mono", StickerStyle(StickerFinish.MONO)),
    Look("Pixel", StickerStyle(StickerFinish.PIXEL)),
)

private val Inks = listOf(0xFFFFFFFF, 0xFF16161A, 0xFFE5484D, 0xFFFF8A3D, 0xFFFFD166, 0xFF46A758, 0xFFA8DADC, 0xFF3E63DD, 0xFF8E4EC6, 0xFFFF7AB6)

/** The cutout in [style], made off the main thread. The last picture stays up until the next is ready. */
@Composable
fun rememberStyled(cut: PixelImage?, style: StickerStyle): ImageBitmap? {
    val codec = LocalGraph.current.services.codec
    return produceState<ImageBitmap?>(null, cut, style) {
        if (cut != null) value = withContext(Dispatchers.Default) { codec.bitmap(StickerStyler.render(cut, style)) }
    }.value
}

/** Finishes shown on the actual cutout, then whatever the chosen one lets you change. */
@Composable
fun StylePicker(cut: PixelImage?, style: StickerStyle, onStyle: (StickerStyle) -> Unit) {
    val small by produceState<PixelImage?>(null, cut) { value = cut?.let { withContext(Dispatchers.Default) { it.shrunk(200) } } }
    Column {
        LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Looks, key = { it.name }) { look ->
                val on = look.style.finish == style.finish && (look.style.finish != StickerFinish.NONE || (look.style.shadow > 0) == (style.shadow > 0))
                val colors = MaterialTheme.colorScheme
                Surface(
                    { if (!on) onStyle(look.style) },
                    Modifier.semantics { selected = on; role(Role.RadioButton) },
                    shape = RoundedCornerShape(if (on) 32.dp else 16.dp),
                    color = if (on) colors.primaryContainer else colors.surfaceContainerHighest,
                ) {
                    Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(76.dp), Alignment.Center) { rememberStyled(small, look.style)?.let { Image(it, null) } }
                        Text(look.name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal = 24.dp)) {
            if (style.hasColor) {
                SectionLabel("Colour")
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    for (ink in Inks) Ink(ink, ink == style.color) { onStyle(style.copy(color = ink)) }
                }
            }
            if (style.hasWidth) Amount("Width", style.width) { onStyle(style.copy(width = it)) }
            Amount("Shadow", style.shadow) { onStyle(style.copy(shadow = it)) }
        }
    }
}

private fun androidx.compose.ui.semantics.SemanticsPropertyReceiver.role(value: Role) { this[androidx.compose.ui.semantics.SemanticsProperties.Role] = value }

@Composable
private fun Ink(argb: Long, on: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = if (on) MaterialShapes.Cookie9Sided.toShape() else MaterialShapes.Circle.toShape()
    Box(
        Modifier.size(48.dp).clip(shape).background(Color(argb)).border(if (on) 3.dp else 1.dp, if (on) colors.primary else colors.outlineVariant, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "Colour ${argb.toString(16).drop(2)}"; selected = on },
        Alignment.Center,
    ) { if (on) Icon(Icons.Rounded.Check, null, tint = if (Color(argb).luminanceIsDark()) Color.White else Color.Black) }
}

/** Reports when let go, so one drag is one change. */
@Composable
private fun Amount(label: String, value: Float, onDone: (Float) -> Unit) {
    var shown by remember(value) { mutableFloatStateOf(value) }
    Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Slider(shown, { shown = it }, Modifier.weight(1f).semantics { contentDescription = label }, onValueChangeFinished = { onDone((shown * 100).toInt() / 100f) })
    }
}

/** Restyles the selected stickers on the canvas itself, which is its own preview. */
@Composable
fun StyleSheet(editor: EditorState, onDismiss: () -> Unit) {
    val graph = LocalGraph.current
    val content = editor.selected.firstNotNullOfOrNull(editor::sticker)
    if (content == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    var cut by remember { mutableStateOf<PixelImage?>(null) }
    LaunchedEffect(content.cutId) { cut = withContext(Dispatchers.IO) { graph.services.codec.pixels(graph.assets.original(content.cutId), 200) } }
    ModalBottomSheet(onDismiss, scrimColor = Color.Transparent) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text("Style", Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp), style = MaterialTheme.typography.headlineMedium)
            StylePicker(cut, content.style, editor::setStyle)
        }
    }
}
