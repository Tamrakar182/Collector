package np.com.manjultamrakar.collector.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.TransformResult
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.star
import kotlin.math.min
import np.com.manjultamrakar.collector.model.ShapeKind

private val FivePointStar = RoundedPolygon.star(5, innerRadius = .48f, rounding = CornerRounding(.12f), innerRounding = CornerRounding(.06f)).let { star ->
    star.transformed { x, y -> TransformResult(y, -x) }.normalized()
}
private val SharpRectangle = RoundedPolygon.rectangle(width = 1f, height = 1f, centerX = .5f, centerY = .5f)
private val SharpTriangle = RoundedPolygon(floatArrayOf(.5f, 0f, 1f, 1f, 0f, 1f))

val ShapeKind.polygon: RoundedPolygon
    get() = when (this) {
        ShapeKind.RECTANGLE -> SharpRectangle
        ShapeKind.ROUNDED -> MaterialShapes.Square
        ShapeKind.ELLIPSE -> MaterialShapes.Circle
        ShapeKind.TRIANGLE -> SharpTriangle
        ShapeKind.STAR -> FivePointStar
        ShapeKind.HEART -> MaterialShapes.Heart
        ShapeKind.COOKIE -> MaterialShapes.Cookie9Sided
        ShapeKind.CLOVER -> MaterialShapes.Clover4Leaf
        ShapeKind.FLOWER -> MaterialShapes.Flower
        ShapeKind.SUNNY -> MaterialShapes.Sunny
        ShapeKind.ARCH -> MaterialShapes.Arch
        ShapeKind.GEM -> MaterialShapes.Gem
        ShapeKind.PILL -> MaterialShapes.Pill
        ShapeKind.OVAL -> MaterialShapes.Oval
        ShapeKind.SEMICIRCLE -> MaterialShapes.SemiCircle
        ShapeKind.SLANTED -> MaterialShapes.Slanted
        ShapeKind.FAN -> MaterialShapes.Fan
        ShapeKind.ARROW -> MaterialShapes.Arrow
        ShapeKind.SOFT_TRIANGLE -> MaterialShapes.Triangle
        ShapeKind.DIAMOND -> MaterialShapes.Diamond
        ShapeKind.CLAMSHELL -> MaterialShapes.ClamShell
        ShapeKind.PENTAGON -> MaterialShapes.Pentagon
        ShapeKind.VERY_SUNNY -> MaterialShapes.VerySunny
        ShapeKind.COOKIE_4 -> MaterialShapes.Cookie4Sided
        ShapeKind.COOKIE_6 -> MaterialShapes.Cookie6Sided
        ShapeKind.COOKIE_7 -> MaterialShapes.Cookie7Sided
        ShapeKind.COOKIE_12 -> MaterialShapes.Cookie12Sided
        ShapeKind.GHOST -> MaterialShapes.Ghostish
        ShapeKind.CLOVER_8 -> MaterialShapes.Clover8Leaf
        ShapeKind.BURST -> MaterialShapes.Burst
        ShapeKind.SOFT_BURST -> MaterialShapes.SoftBurst
        ShapeKind.BOOM -> MaterialShapes.Boom
        ShapeKind.SOFT_BOOM -> MaterialShapes.SoftBoom
        ShapeKind.PUFFY -> MaterialShapes.Puffy
        ShapeKind.PUFFY_DIAMOND -> MaterialShapes.PuffyDiamond
        ShapeKind.PIXEL_CIRCLE -> MaterialShapes.PixelCircle
        ShapeKind.PIXEL_TRIANGLE -> MaterialShapes.PixelTriangle
        ShapeKind.BUN -> MaterialShapes.Bun
    }

val CoverKinds = ShapeKind.entries - setOf(ShapeKind.RECTANGLE, ShapeKind.TRIANGLE)

fun Enum<*>.spoken() = name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)

class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path: Path = morph.toPath(progress)
        val b = path.getBounds()
        val fit = min(size.width / b.width, size.height / b.height)
        path.transform(
            Matrix().apply {
                translate(size.width / 2, size.height / 2)
                scale(fit, fit)
                translate(-b.center.x, -b.center.y)
            },
        )
        return Outline.Generic(path)
    }
}

@Composable
fun morphingShape(rest: RoundedPolygon, active: RoundedPolygon, on: Boolean): Shape {
    val morph = remember(rest, active) { Morph(rest, active) }
    val progress by animateFloatAsState(if (on) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec())
    return remember(morph, progress) { MorphShape(morph, progress.coerceIn(0f, 1f)) }
}

@Composable
fun pressShape(rest: RoundedPolygon, pressed: RoundedPolygon, source: InteractionSource): Shape {
    val down by source.collectIsPressedAsState()
    return morphingShape(rest, pressed, down)
}
