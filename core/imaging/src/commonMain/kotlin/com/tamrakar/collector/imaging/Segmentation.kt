package com.tamrakar.collector.imaging

/** What an engine can do, so the editor can offer only that. */
data class SegmenterCapabilities(
    /** Can cut out whatever is at a point, not just things it recognised by itself. */
    val anyPoint: Boolean,
    /** Honours prompts with [Prompt.keep] false. */
    val negativePrompts: Boolean,
)

/** A point in pixels of the image, on something wanted ([keep]) or not. */
data class Prompt(val x: Float, val y: Float, val keep: Boolean = true)

class SubjectMask(val mask: Mask, /** 0 to 1; how sure the engine is that this is a thing. */ val confidence: Float)

/**
 * Finds things in photos. The editor knows only this; which model does it is decided where the app
 * is put together. Nothing is loaded until first use. Calls are run one at a time off the main
 * thread and stop between steps when cancelled. Passing the same [PixelImage] again reuses work.
 */
interface SubjectSegmenter {
    val capabilities: SegmenterCapabilities

    /** The photo's main subjects, most prominent first, each with its own mask. */
    suspend fun subjects(image: PixelImage): List<SubjectMask>

    /** The thing the [prompts] point at, or null if there is nothing there. */
    suspend fun select(image: PixelImage, prompts: List<Prompt>): SubjectMask?

    /** Frees models and cached images. The next call loads them again. */
    suspend fun release()
}
