package np.com.manjultamrakar.collector.rendering

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.max
import np.com.manjultamrakar.collector.design.Voices
import np.com.manjultamrakar.collector.model.NoteContent
import np.com.manjultamrakar.collector.model.TextContent
import np.com.manjultamrakar.collector.model.TextPlacement
import np.com.manjultamrakar.collector.model.TextVoice

class TextStage {
    private var voices: Voices? = null
    private var resolver: FontFamily.Resolver? = null

    fun install(voices: Voices, resolver: FontFamily.Resolver) {
        if (this.voices?.rounded == voices.rounded) return
        this.voices = voices
        this.resolver = resolver
    }

    fun measurer(): TextMeasurer? = resolver?.let { TextMeasurer(it, Density(PRECISION, 1f), LayoutDirection.Ltr, cacheSize = 0) }

    fun style(voice: TextVoice, weight: Int, size: Float, placement: TextPlacement): TextStyle {
        val family = when (voice) {
            TextVoice.PLAIN -> voices?.text
            TextVoice.ROUNDED -> voices?.rounded
            TextVoice.WIDE -> voices?.wide
            TextVoice.NARROW -> voices?.narrow
        }
        return TextStyle(
            fontFamily = family, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = 1.2.em, fontSynthesis = FontSynthesis.None,
            textAlign = when (placement) {
                TextPlacement.START -> TextAlign.Start
                TextPlacement.CENTER -> TextAlign.Center
                TextPlacement.END -> TextAlign.End
            },
        )
    }

    fun style(content: TextContent) = style(content.voice, content.weight, content.size, content.placement)
    fun style(content: NoteContent) = style(content.voice, NOTE_WEIGHT, content.size, content.placement)

    fun lay(measurer: TextMeasurer, text: String, style: TextStyle, width: Double): TextLayoutResult {
        val pixels = max(1, ceil(width * PRECISION).toInt())
        return measurer.measure(text, style, constraints = Constraints(minWidth = pixels, maxWidth = pixels))
    }

    fun lineOf(text: String, voice: TextVoice, weight: Int, size: Float, width: Double): TextLayoutResult? = measurer()?.measure(
        text, style(voice, weight, size, TextPlacement.START), TextOverflow.Ellipsis, softWrap = false, maxLines = 1,
        constraints = Constraints(maxWidth = max(1, (width * PRECISION).toInt())),
    )

    fun sizeOf(content: TextContent): Pair<Double, Double>? {
        val measurer = measurer() ?: return null
        val style = style(content)
        val free = measurer.measure(content.text, style, constraints = Constraints(maxWidth = (MAX_TEXT_WIDTH * PRECISION).toInt()))
        val width = (free.size.width + 1.0) / PRECISION
        val laid = lay(measurer, content.text, style, width)
        val margin = 2 * marginOf(content)
        return width + margin to laid.size.height / PRECISION.toDouble() + margin
    }

    fun heightOf(note: NoteContent, width: Double): Double? {
        val laid = lay(measurer() ?: return null, note.text, style(note), width - 2 * NOTE_MARGIN)
        return max(width, laid.size.height / PRECISION + 2 * NOTE_MARGIN)
    }

    companion object {
        const val PRECISION = 4f
        const val MAX_TEXT_WIDTH = 320.0
        const val NOTE_SIDE = 180.0
        const val NOTE_MARGIN = 18.0
        const val NOTE_WEIGHT = 600

        fun marginOf(content: TextContent) = if (content.background == null) 0.0 else content.size * .45
    }
}
