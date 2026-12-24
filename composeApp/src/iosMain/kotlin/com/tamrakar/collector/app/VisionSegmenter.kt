@file:OptIn(ExperimentalForeignApi::class)

package com.tamrakar.collector.app

import com.tamrakar.collector.imaging.Mask
import com.tamrakar.collector.imaging.PixelImage
import com.tamrakar.collector.imaging.Prompt
import com.tamrakar.collector.imaging.SegmenterCapabilities
import com.tamrakar.collector.imaging.SubjectMask
import com.tamrakar.collector.imaging.SubjectSegmenter
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import platform.CoreVideo.CVPixelBufferGetBaseAddress
import platform.CoreVideo.CVPixelBufferGetBytesPerRow
import platform.CoreVideo.CVPixelBufferGetHeight
import platform.CoreVideo.CVPixelBufferGetWidth
import platform.CoreVideo.CVPixelBufferLockBaseAddress
import platform.CoreVideo.CVPixelBufferRelease
import platform.CoreVideo.CVPixelBufferUnlockBaseAddress
import platform.CoreVideo.kCVPixelBufferLock_ReadOnly
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSIndexSet
import platform.Foundation.create
import platform.Vision.VNGenerateForegroundInstanceMaskRequest
import platform.Vision.VNImageRequestHandler
import platform.Vision.VNInstanceMaskObservation
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned

/**
 * Apple's own subject lifting (iOS 17). It finds whole foreground objects by itself; a tap chooses
 * among those, so unlike Magic Touch it cannot cut out an arbitrary part.
 */
internal class VisionSegmenter : SubjectSegmenter {
    override val capabilities = SegmenterCapabilities(anyPoint = true, negativePrompts = false)
    private val lane = Dispatchers.IO.limitedParallelism(1)
    private var source: PixelImage? = null
    private var found: List<SubjectMask> = emptyList()

    override suspend fun subjects(image: PixelImage): List<SubjectMask> = withContext(lane) {
        if (source !== image) {
            found = lift(image)
            source = image
        }
        ensureActive()
        found
    }

    override suspend fun select(image: PixelImage, prompts: List<Prompt>): SubjectMask? {
        val all = subjects(image)
        val at = prompts.firstOrNull { it.keep } ?: return null
        val i = at.y.toInt() * image.width + at.x.toInt()
        return all.filter { it.mask.alpha[i].toInt() and 255 > 127 }.maxByOrNull { it.mask.alpha[i].toInt() and 255 }
    }

    override suspend fun release() = withContext(lane) {
        source = null
        found = emptyList()
    }

    private fun lift(image: PixelImage): List<SubjectMask> = memScoped {
        val png = IosImageCodec.bytes(image, lossless = true)
        val data = png.usePinned { NSData.create(bytes = it.addressOf(0), length = png.size.toULong()) }
        val handler = VNImageRequestHandler(data, emptyMap<Any?, Any>())
        val problem = alloc<ObjCObjectVar<NSError?>>()
        var request = VNGenerateForegroundInstanceMaskRequest()
        if (!handler.performRequests(listOf(request), problem.ptr)) {
            // Some devices, and simulators, cannot run it on the neural engine.
            request = VNGenerateForegroundInstanceMaskRequest()
            @Suppress("DEPRECATION")
            request.usesCPUOnly = true
            if (!handler.performRequests(listOf(request), problem.ptr)) {
                platform.Foundation.NSLog("Vision: ${problem.value?.domain} ${problem.value?.code} ${problem.value?.localizedDescription}")
                throw VisionFailure(problem.value?.code)
            }
        }
        val seen = request.results?.firstOrNull() as? VNInstanceMaskObservation ?: return emptyList()
        val masks = ArrayList<SubjectMask>()
        for (index in 1..MAX_SUBJECTS) {
            if (!seen.allInstances.containsIndex(index.toULong())) continue
            val buffer = seen.generateScaledMaskForImageForInstances(NSIndexSet.indexSetWithIndex(index.toULong()), handler, problem.ptr)
                ?: throw VisionFailure(problem.value?.code)
            try {
                CVPixelBufferLockBaseAddress(buffer, kCVPixelBufferLock_ReadOnly)
                val w = CVPixelBufferGetWidth(buffer).toInt()
                val h = CVPixelBufferGetHeight(buffer).toInt()
                val stride = CVPixelBufferGetBytesPerRow(buffer).toInt() / 4
                val values = CVPixelBufferGetBaseAddress(buffer)!!.reinterpret<FloatVar>()
                val alpha = FloatArray(w * h) { values[it / w * stride + it % w] }
                CVPixelBufferUnlockBaseAddress(buffer, kCVPixelBufferLock_ReadOnly)
                masks += SubjectMask(Mask.of(w, h, alpha).resized(image.width, image.height), seen.confidence)
            } finally {
                CVPixelBufferRelease(buffer)
            }
        }
        return masks.sortedByDescending { it.mask.share() }
    }

    private class VisionFailure(code: Long?) : Exception("Vision error $code")

    private companion object { const val MAX_SUBJECTS = 8 }
}
