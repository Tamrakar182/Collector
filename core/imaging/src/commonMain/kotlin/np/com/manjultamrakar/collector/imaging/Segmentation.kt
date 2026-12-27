package np.com.manjultamrakar.collector.imaging

data class SegmenterCapabilities(
    val anyPoint: Boolean,
    val negativePrompts: Boolean,
)

data class Prompt(val x: Float, val y: Float, val keep: Boolean = true)

class SubjectMask(val mask: Mask, val confidence: Float)

interface SubjectSegmenter {
    val capabilities: SegmenterCapabilities

    suspend fun subjects(image: PixelImage): List<SubjectMask>

    suspend fun select(image: PixelImage, prompts: List<Prompt>): SubjectMask?

    suspend fun release()
}
