package com.tamrakar.collector.segmentation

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
import com.tamrakar.collector.imaging.MaskOps
import com.tamrakar.collector.imaging.Prompt
import java.nio.ByteOrder

/**
 * MediaPipe Magic Touch v2, adapted from CutOut. The encoder runs once per image in [use]; each
 * [segment] after that only runs the small decoder, so more taps on the same photo are cheap.
 * On the CPU, which Google measures as the faster delegate for this model.
 */
internal class MagicTouch(context: Context) : AutoCloseable {
    private val segmenter = InteractiveSegmenter.createFromOptions(
        context,
        InteractiveSegmenterOptions.builder().setBaseOptions(
            BaseOptions.builder()
                .setModelAssetPath("segment.task")
                .setDelegate(Delegate.CPU)
                // CutOut measured 2 threads as faster than 4, 6 or 8: the decoder is memory bound.
                .setDelegateOptions(BaseOptions.DelegateOptions.CpuOptions.builder().setNumThreads(2).setUseXnnpack(true).build())
                .build(),
        ).build(),
    )
    private var source: Bitmap? = null
    private var current: MPImage? = null

    fun use(image: Bitmap) {
        if (image === source) return
        current?.close()
        // Closing an MPImage recycles its bitmap, so MediaPipe gets a copy of its own.
        val copy = BitmapImageBuilder(image.copy(Bitmap.Config.ARGB_8888, false)).build()
        segmenter.setImage(copy)
        current = copy
        source = image
    }

    /** Probability per pixel of the image in [use]. */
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
