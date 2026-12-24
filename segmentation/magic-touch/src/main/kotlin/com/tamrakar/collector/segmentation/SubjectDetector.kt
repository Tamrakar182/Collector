package com.tamrakar.collector.segmentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import kotlin.math.max

/** A detected object, in image pixels. */
internal class Subject(val box: RectF, val score: Float)

/** EfficientDet-Lite2 through MediaPipe, adapted from CutOut. Finds where to point Magic Touch. */
internal class SubjectDetector(context: Context) : AutoCloseable {
    private val detector = ObjectDetector.createFromOptions(
        context,
        ObjectDetector.ObjectDetectorOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("detect.tflite").setDelegate(Delegate.CPU).build())
            .setMaxResults(6)
            .setScoreThreshold(.3f)
            .build(),
    )

    fun detect(image: Bitmap): List<Subject> {
        // The model sees 448 px, so a smaller copy loses nothing.
        val k = minOf(1f, 640f / max(image.width, image.height))
        val copy = if (k < 1f) Bitmap.createScaledBitmap(image, max(1, (image.width * k).toInt()), max(1, (image.height * k).toInt()), true)
        else image.copy(Bitmap.Config.ARGB_8888, false)
        val sx = image.width / copy.width.toFloat()
        val sy = image.height / copy.height.toFloat()
        return BitmapImageBuilder(copy).build().use { mp ->
            detector.detect(mp).detections().map { d ->
                val b = d.boundingBox()
                Subject(RectF(b.left * sx, b.top * sy, b.right * sx, b.bottom * sy), d.categories().maxOfOrNull { it.score() } ?: 0f)
            }
        }
    }

    override fun close() = detector.close()
}
