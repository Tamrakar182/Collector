package np.com.manjultamrakar.collector.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import np.com.manjultamrakar.collector.app.LocalGraph
import np.com.manjultamrakar.collector.app.PlatformBackHandler
import np.com.manjultamrakar.collector.design.Choice
import np.com.manjultamrakar.collector.model.ElementContent
import np.com.manjultamrakar.collector.model.NoteContent
import np.com.manjultamrakar.collector.model.TextContent
import np.com.manjultamrakar.collector.model.TextPlacement
import np.com.manjultamrakar.collector.model.TextVoice
import np.com.manjultamrakar.collector.rendering.inkOn

private const val MAX_CHARACTERS = 5_000

private val ElementContent.words get() = when (this) {
    is TextContent -> text
    is NoteContent -> text
    else -> ""
}

@Composable
fun WritingScreen(editor: EditorState, writing: Writing) {
    val stage = LocalGraph.current.text
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    var field by remember(writing) { mutableStateOf(TextFieldValue(writing.content.words, TextRange(writing.content.words.length))) }
    val content = writing.content
    LaunchedEffect(writing) { focus.requestFocus() }
    PlatformBackHandler { editor.tools.endWriting(save = true) }

    Box(
        Modifier.fillMaxSize().background(colors.surface)
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Done") { editor.tools.endWriting(save = true) },
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.SpaceBetween) {
                TextButton({ editor.tools.endWriting(save = false) }) { Text("Cancel") }
                Button({ editor.tools.endWriting(save = true) }) { Text("Done") }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp).verticalScroll(rememberScrollState()), Alignment.Center) {
                val paper = when (content) {
                    is NoteContent -> Color(content.color)
                    is TextContent -> content.background?.let { Color(it) }
                    else -> null
                }
                val ink = (content as? TextContent)?.color?.let { Color(it) } ?: paper?.let(::inkOn) ?: colors.onSurface
                val style = when (content) {
                    is NoteContent -> stage.style(content)
                    is TextContent -> stage.style(content)
                    else -> MaterialTheme.typography.bodyLarge
                }
                BasicTextField(
                    field,
                    {
                        if (it.text.length <= MAX_CHARACTERS) {
                            field = it
                            when (val c = writing.content) {
                                is NoteContent -> writing.content = c.copy(text = it.text)
                                is TextContent -> writing.content = c.copy(text = it.text)
                                else -> Unit
                            }
                        }
                    },
                    Modifier.focusRequester(focus).widthIn(max = 320.dp).fillMaxWidth()
                        .then(if (paper == null) Modifier else Modifier.clip(RoundedCornerShape(if (content is NoteContent) 4.dp else 16.dp)).background(paper).padding(18.dp))
                        .then(if (content is NoteContent) Modifier.heightIn(min = 144.dp) else Modifier)
                        .semantics { contentDescription = if (content is NoteContent) "Note" else "Text" },
                    textStyle = style.copy(color = ink),
                    cursorBrush = SolidColor(ink),
                )
            }
            Surface(Modifier.fillMaxWidth().padding(12.dp), RoundedCornerShape(28.dp), colors.surfaceContainerHigh) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) { WritingStyle(content) { writing.content = it } }
            }
        }
    }
}

@Composable
fun WritingStyle(content: ElementContent, onChange: (ElementContent) -> Unit) {
    val voice = (content as? TextContent)?.voice ?: (content as? NoteContent)?.voice ?: return
    val placement = (content as? TextContent)?.placement ?: (content as? NoteContent)?.placement ?: return
    if (content is NoteContent) InkRow(content.color, NoteColors, automatic = false) { onChange(content.copy(color = it ?: content.color)) }
    if (content is TextContent) InkRow(content.color, Inks, automatic = true) { onChange(content.copy(color = it)) }
    Choice(TextVoice.entries, voice, { it.label }, { onChange(if (content is TextContent) content.copy(voice = it) else (content as NoteContent).copy(voice = it)) })
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Choice(TextPlacement.entries, placement, { it.label }, { onChange(if (content is TextContent) content.copy(placement = it) else (content as NoteContent).copy(placement = it)) }, Modifier.weight(1f, fill = false))
    }
    if (content is TextContent) {
        Choice(TextWeights, content.weight, { weight -> TextWeightNames.getValue(weight) }, { onChange(content.copy(weight = it)) })
    }
}

private val TextWeightNames = mapOf(400 to "Regular", 700 to "Bold", 900 to "Black")
private val TextWeights = TextWeightNames.keys.toList()

private val TextVoice.label get() = when (this) {
    TextVoice.PLAIN -> "Plain"
    TextVoice.ROUNDED -> "Round"
    TextVoice.WIDE -> "Wide"
    TextVoice.NARROW -> "Narrow"
}

private val TextPlacement.label get() = when (this) {
    TextPlacement.START -> "Left"
    TextPlacement.CENTER -> "Centre"
    TextPlacement.END -> "Right"
}
