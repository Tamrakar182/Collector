package np.com.manjultamrakar.collector.segmentation

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.components.containers.NormalizedKeypoint
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.interactivesegmenter.InteractiveSegmenter
import com.google.mediapipe.tasks.vision.interactivesegmenter.InteractiveSegmenterOptions
import com.google.mediapipe.tasks.vision.interactivesegmenter.Stroke
import java.nio.ByteOrder
import np.com.manjultamrakar.collector.imaging.MaskOps
import np.com.manjultamrakar.collector.imaging.Prompt

internal class MagicTouch(context: Context) : AutoCloseable {
    private val segmenter = InteractiveSegmenter.createFromOptions(
        context,
        InteractiveSegmenterOptions.builder().setBaseOptions(
            BaseOptions.builder()
                .setModelAssetPath("segment.task")
                .setDelegate(Delegate.CPU)
                .setDelegateOptions(BaseOptions.DelegateOptions.CpuOptions.builder().setNumThreads(2).setUseXnnpack(true).build())
                .build(),
        ).build(),
    )
    private var source: Bitmap? = null
    private var current: MPImage? = null

    fun use(image: Bitmap) {
        if (image === source) return
        current?.close()
        val copy = BitmapImageBuilder(image.copy(Bitmap.Config.ARGB_8888, false)).build()
        segmenter.setImage(copy)
        current = copy
        source = image
    }

    fun segment(prompts: List<Prompt>): FloatArray {
        val image = checkNotNull(source)
        val strokes = prompts.groupBy { it.keep }.map { (keep, points) ->
            Stroke.builder()
                .setBrushMode(if (keep) Stroke.BrushMode.POSITIVE else Stroke.BrushMode.NEGATIVE)
                .setPoints(points.map { NormalizedKeypoint.create(it.x / image.width, it.y / image.height) })
                .setCompleted(true)
                .build()
        }
        return segmenter.segment(strokes).use { mask ->
            val values = FloatArray(mask.width * mask.height)
            ByteBufferExtractor.extract(mask, MPImage.IMAGE_FORMAT_VEC32F1).order(ByteOrder.nativeOrder()).asFloatBuffer().get(values)
            if (mask.width == image.width && mask.height == image.height) values
            else MaskOps.resample(values, mask.width, mask.height, image.width, image.height)
        }
    }

    override fun close() {
        current?.close()
        segmenter.close()
        current = null
        source = null
    }
}
