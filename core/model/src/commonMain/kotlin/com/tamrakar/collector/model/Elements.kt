package com.tamrakar.collector.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Placement in world space. [x]/[y] is the centre, [width]/[height] the unscaled size,
 * [rotation] is in degrees, clockwise on screen.
 */
@Serializable
data class ElementTransform(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val rotation: Double = 0.0,
    val scale: Double = 1.0,
) {
    val scaledWidth get() = width * scale
    val scaledHeight get() = height * scale
}

/**
 * The envelope every canvas element shares. What makes a photo a photo lives in [content], which
 * stays raw JSON here: a type this build has never heard of is carried, saved and moved unchanged.
 */
@Serializable
data class CanvasElement(
    val id: String,
    val type: String,
    val schemaVersion: Int,
    val transform: ElementTransform,
    /** Draw order. Fractional so one element can move between two others without touching them. */
    val z: Double,
    val content: JsonObject,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val createdAt: Long,
    val modifiedAt: Long,
    val groupId: String? = null,
    val contributorId: String? = null,
    val metadata: Map<String, String> = emptyMap(),
) {
    val attributes get() = ElementAttributes(opacity, visible, locked)

    companion object {
        /** Stable draw order: ties on [z] are broken by id, so every device agrees. */
        val DrawOrder: Comparator<CanvasElement> = Comparator { a, b ->
            val byZ = a.z.compareTo(b.z)
            if (byZ != 0) byZ else a.id.compareTo(b.id)
        }
    }
}

@Serializable
data class ElementAttributes(val opacity: Float, val visible: Boolean, val locked: Boolean)

@Serializable
enum class CanvasPattern { DOTS, GRID, LINES, NONE }

@Serializable
enum class CoverShape { COOKIE, CLOVER, FLOWER, SUNNY, SQUIRCLE, ARCH, PILL, GEM }

/** How a collection looks. [background] null means "follow the theme's surface". */
@Serializable
data class DocumentAppearance(
    val theme: String = "tangerine",
    val background: Long? = null,
    val pattern: CanvasPattern = CanvasPattern.DOTS,
    val cover: CoverShape = CoverShape.COOKIE,
)
