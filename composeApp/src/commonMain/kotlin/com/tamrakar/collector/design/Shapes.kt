package com.tamrakar.collector.design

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
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.tamrakar.collector.model.CoverShape

val CoverShape.polygon: RoundedPolygon
    get() = when (this) {
        CoverShape.COOKIE -> MaterialShapes.Cookie9Sided
        CoverShape.CLOVER -> MaterialShapes.Clover4Leaf
        CoverShape.FLOWER -> MaterialShapes.Flower
        CoverShape.SUNNY -> MaterialShapes.Sunny
        CoverShape.SQUIRCLE -> MaterialShapes.Square
        CoverShape.ARCH -> MaterialShapes.Arch
        CoverShape.PILL -> MaterialShapes.Pill
        CoverShape.GEM -> MaterialShapes.Gem
    }

/** A shape part of the way between two polygons, stretched to fill whatever it is applied to. */
class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path: Path = morph.toPath(progress)
        val b = path.getBounds()
        path.transform(
            Matrix().apply {
                scale(size.width / b.width, size.height / b.height)
                translate(-b.left, -b.top)
            },
        )
        return Outline.Generic(path)
    }
}

/** Springs from [rest] towards [active] while [on]. */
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
