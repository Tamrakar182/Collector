@file:OptIn(ExperimentalTextApi::class)

package np.com.manjultamrakar.collector.design

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import np.com.manjultamrakar.collector.resources.Res
import np.com.manjultamrakar.collector.resources.google_sans_flex
import org.jetbrains.compose.resources.Font

@Composable
private fun flex(weights: IntProgression, round: Float, width: Float = 100f) = FontFamily(
    weights.map { w ->
        Font(
            Res.font.google_sans_flex,
            weight = FontWeight(w),
            variationSettings = FontVariation.Settings(
                FontVariation.weight(w),
                FontVariation.width(width),
                FontVariation.Setting("ROND", round),
            ),
        )
    },
)

class Voices(
    val text: FontFamily,
    val rounded: FontFamily,
    val wide: FontFamily,
    val narrow: FontFamily,
)

@Composable
fun voices() = Voices(
    text = flex(400..700 step 100, round = 0f),
    rounded = flex(300..1000 step 50, round = 100f),
    wide = flex(300..1000 step 50, round = 100f, width = 125f),
    narrow = flex(500..800 step 100, round = 50f, width = 82f),
)

@Composable
fun collectorTypography(): Typography {
    val v = voices()
    val b = Typography()
    fun TextStyle.of(family: FontFamily, weight: Int) = copy(fontFamily = family, fontWeight = FontWeight(weight))
    return Typography(
        displayLarge = b.displayLarge.of(v.wide, 850).copy(letterSpacing = (-.03).em),
        displayMedium = b.displayMedium.of(v.wide, 850).copy(letterSpacing = (-.03).em),
        displaySmall = b.displaySmall.of(v.wide, 800).copy(letterSpacing = (-.02).em),
        headlineLarge = b.headlineLarge.of(v.rounded, 800),
        headlineMedium = b.headlineMedium.of(v.rounded, 750),
        headlineSmall = b.headlineSmall.of(v.rounded, 750),
        titleLarge = b.titleLarge.of(v.rounded, 700),
        titleMedium = b.titleMedium.of(v.rounded, 700),
        titleSmall = b.titleSmall.of(v.rounded, 700),
        bodyLarge = b.bodyLarge.of(v.text, 400),
        bodyMedium = b.bodyMedium.of(v.text, 400),
        bodySmall = b.bodySmall.of(v.text, 400),
        labelLarge = b.labelLarge.of(v.rounded, 650),
        labelMedium = b.labelMedium.of(v.narrow, 600),
        labelSmall = b.labelSmall.of(v.narrow, 600),
    )
}

@Composable
fun SpringWeightText(
    text: String,
    style: TextStyle,
    weight: Int,
    modifier: Modifier = Modifier,
    from: Int = weight,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
) {
    val still = LocalReducedMotion.current
    var target by remember { mutableStateOf(if (still) weight else from) }
    LaunchedEffect(weight) { target = weight }
    val animated by animateIntAsState(target, MaterialTheme.motionScheme.slowSpatialSpec())
    val stepped = (animated / 50 * 50).coerceIn(300, 1000)
    Text(text, modifier, color, style = style.copy(fontWeight = FontWeight(stepped)), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}
