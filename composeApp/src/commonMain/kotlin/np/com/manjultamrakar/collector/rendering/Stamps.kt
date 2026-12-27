package np.com.manjultamrakar.collector.rendering

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

class Stamp(val image: ImageBitmap, val longest: Int, val ratio: Float, val ink: Color) {
    val bytes get() = image.width.toLong() * image.height * 4
    var usedAt = 0L
}

class Stamps {
    private val live = HashSet<Stamp>()
    private val paint = Paint().apply { filterQuality = FilterQuality.Low; isAntiAlias = true }
    private var bytes = 0L
    private var frame = 0L
    private var sweptAt = 0L
    private var left = 0

    fun beginFrame() {
        frame++
        left = PER_FRAME
    }

    fun drop(stamp: Stamp?) {
        if (stamp != null && live.remove(stamp)) bytes -= stamp.bytes
    }

    fun obtain(known: Stamp?, scope: ElementScope, draw: (ElementScope) -> Unit): Stamp? {
        val side = max(scope.width, scope.height)
        if (side > LARGEST) return null
        val ratio = scope.width / scope.height
        val fits = known != null && known in live && known.ink == scope.ink && abs(known.ratio - ratio) < ratio * 1e-3f && side <= known.longest
        if (fits) return known.also { it.usedAt = frame }
        if (left <= 0) return null
        if (bytes > BUDGET) sweep()
        if (bytes > BUDGET) return null
        left--
        drop(known)
        return make(scope, if (side <= LARGEST / 2) LARGEST / 2 else LARGEST, ratio, draw).also {
            it.usedAt = frame
            live += it
            bytes += it.bytes
        }
    }

    private fun make(scope: ElementScope, longest: Int, ratio: Float, draw: (ElementScope) -> Unit): Stamp {
        val enlarge = longest / max(scope.width, scope.height)
        val width = scope.width * enlarge
        val height = scope.height * enlarge
        val image = ImageBitmap(ceil(width).toInt() + 2 * PADDING, ceil(height).toInt() + 2 * PADDING)
        val canvas = Canvas(image)
        canvas.translate(image.width / 2f, image.height / 2f)
        val own = ElementScope(canvas, scope.images, scope.placeholder, scope.outline, scope.ink)
        own.width = width
        own.height = height
        own.unit = scope.unit * enlarge
        own.prepared = scope.prepared
        draw(own)
        scope.prepared = own.prepared
        return Stamp(image, longest, ratio, scope.ink)
    }

    fun draw(stamp: Stamp, scope: ElementScope) {
        val shrink = max(scope.width, scope.height) / stamp.longest
        val size = IntSize(stamp.image.width, stamp.image.height)
        paint.alpha = scope.alpha
        scope.canvas.save()
        scope.canvas.scale(shrink, shrink)
        scope.canvas.translate(-size.width / 2f, -size.height / 2f)
        scope.canvas.drawImageRect(stamp.image, IntOffset.Zero, size, IntOffset.Zero, size, paint)
        scope.canvas.restore()
    }

    private fun sweep() {
        if (frame - sweptAt < IDLE_FRAMES) return
        sweptAt = frame
        live.filter { frame - it.usedAt > IDLE_FRAMES }.forEach(::drop)
    }

    private companion object {
        const val LARGEST = 128
        const val PADDING = 4
        const val PER_FRAME = 64
        const val IDLE_FRAMES = 60
        const val BUDGET = 48L shl 20
    }
}
