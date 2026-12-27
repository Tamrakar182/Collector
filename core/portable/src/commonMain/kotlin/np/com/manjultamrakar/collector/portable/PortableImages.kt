package np.com.manjultamrakar.collector.portable

import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.ByteString
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.encodeUtf8
import okio.EOFException
import okio.FileHandle
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

internal class ImageHeader(val mime: String, val width: Int, val height: Int) {
    fun fits(limits: PortableLimits): Boolean {
        val pixels = if (mime == JPEG) limits.jpegPixels else limits.otherPixels
        return width in 1..limits.imageSide && height in 1..limits.imageSide && width.toLong() * height <= pixels
    }

    companion object {
        const val JPEG = "image/jpeg"
        const val PNG = "image/png"
        const val WEBP = "image/webp"
    }
}

internal class PortableImages(private val files: FileSystem) {
    private enum class Kind { JPEG, PNG, WEBP }

    private fun kindOf(source: BufferedSource): Kind? = when {
        source.rangeEquals(0, JpegStart) -> Kind.JPEG
        source.rangeEquals(0, PngStart) -> Kind.PNG
        source.rangeEquals(0, Riff) && source.rangeEquals(8, Webp) -> Kind.WEBP
        else -> null
    }

    fun header(path: Path): ImageHeader? = files.source(path).buffer().use { source ->
        try {
            when (kindOf(source)) {
                Kind.JPEG -> jpegHeader(source)
                Kind.PNG -> {
                    source.skip(8)
                    if (source.readInt() != 13 || source.readUtf8(4) != "IHDR") null else ImageHeader(ImageHeader.PNG, source.readInt(), source.readInt())
                }
                Kind.WEBP -> webpHeader(source)
                null -> null
            }
        } catch (_: EOFException) {
            null
        }
    }

    fun withoutMetadata(from: Path, to: Path): Boolean = files.source(from).buffer().use { source ->
        try {
            when (kindOf(source)) {
                Kind.JPEG -> files.write(to) { cleanJpeg(source, this) }
                Kind.PNG -> files.write(to) { cleanPng(source, this) }
                Kind.WEBP -> files.openReadOnly(from).use { handle -> files.write(to) { cleanWebp(handle, this) } }
                null -> false
            }
        } catch (_: EOFException) {
            false
        }
    }

    private fun marker(source: BufferedSource): Int {
        if (source.readByte().toInt() and 255 != 0xFF) return -1
        var m = 0xFF
        while (m == 0xFF) m = source.readByte().toInt() and 255
        return m
    }

    private fun isBare(marker: Int) = marker == 1 || marker in 0xD0..0xD7

    private fun jpegHeader(source: BufferedSource): ImageHeader? {
        source.skip(2)
        while (true) {
            val m = marker(source)
            if (m <= 0 || m == 0xD9 || m == 0xDA) return null
            if (isBare(m)) continue
            val length = (source.readShort().toInt() and 0xFFFF) - 2
            if (length < 0) return null
            if (m in 0xC0..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) {
                source.skip(1)
                val height = source.readShort().toInt() and 0xFFFF
                return ImageHeader(ImageHeader.JPEG, source.readShort().toInt() and 0xFFFF, height)
            }
            source.skip(length.toLong())
        }
    }

    private fun cleanJpeg(source: BufferedSource, sink: BufferedSink): Boolean {
        source.skip(2)
        sink.writeShort(0xFFD8)
        var turned = false
        while (true) {
            val m = marker(source)
            if (m <= 0) return false
            if (m == 0xD9) {
                sink.writeShort(0xFFD9)
                return true
            }
            if (isBare(m)) {
                sink.writeShort(0xFF00 or m)
                continue
            }
            val length = source.readShort().toInt() and 0xFFFF
            if (length < 2) return false
            val body = source.readByteString(length - 2L)
            if (m == 0xE1) {
                val orientation = if (!turned && body.startsWith(ExifStart)) orientationOf(body.substring(6)) else 1
                if (orientation > 1) {
                    turned = true
                    val tiff = tiffWith(orientation)
                    sink.writeShort(0xFFE1).writeShort(ExifStart.size + tiff.size + 2).write(ExifStart).write(tiff)
                }
            } else if (belongsInJpeg(m, body)) {
                sink.writeShort(0xFF00 or m).writeShort(length).write(body)
            }
            if (m == 0xDA && !copyScan(source, sink)) return false
        }
    }

    private fun belongsInJpeg(marker: Int, body: ByteString) = when (marker) {
        in 0xC0..0xCF, 0xDA, 0xDB, 0xDC, 0xDD, 0xDE, 0xDF -> true
        0xE0 -> body.size == 14 && body.startsWith("JFIF\u0000".encodeUtf8())
        0xE2 -> body.startsWith("ICC_PROFILE\u0000".encodeUtf8())
        0xEE -> body.size == 12 && body.startsWith("Adobe".encodeUtf8())
        else -> false
    }

    private fun copyScan(source: BufferedSource, sink: BufferedSink): Boolean {
        while (true) {
            if (!source.request(2)) return false
            val at = source.buffer.indexOf(0xFF.toByte())
            if (at != 0L) {
                sink.write(source, if (at < 0) source.buffer.size else at)
                continue
            }
            val next = source.buffer[1].toInt() and 255
            if (next == 0 || next in 0xD0..0xD7) sink.write(source, 2) else return true
        }
    }

    private fun cleanPng(source: BufferedSource, sink: BufferedSink): Boolean {
        sink.write(source, 8)
        while (true) {
            val length = source.readInt()
            if (length < 0) return false
            val type = source.readUtf8(4)
            if (type == "eXIf" && length <= MAX_EXIF) {
                val orientation = orientationOf(source.readByteString(length.toLong()))
                source.skip(4)
                if (orientation > 1) {
                    val chunk = "eXIf".encodeToByteArray() + tiffWith(orientation)
                    sink.writeInt(chunk.size - 4).write(chunk).writeInt(Crc32().apply { update(chunk) }.value.toInt())
                }
            } else if (type in PngChunks) {
                sink.writeInt(length).writeUtf8(type).write(source, length + 4L)
            } else {
                source.skip(length + 4L)
            }
            if (type == "IEND") return true
        }
    }

    private fun webpHeader(source: BufferedSource): ImageHeader? {
        source.skip(12)
        val type = source.readUtf8(4)
        source.skip(4)
        fun size24() = (source.readShortLe().toInt() and 0xFFFF or (source.readByte().toInt() and 255 shl 16)) + 1
        return when (type) {
            "VP8X" -> {
                source.skip(4)
                val width = size24()
                ImageHeader(ImageHeader.WEBP, width, size24())
            }
            "VP8L" -> {
                if (source.readByte().toInt() != 0x2F) return null
                val bits = source.readIntLe()
                ImageHeader(ImageHeader.WEBP, (bits and 0x3FFF) + 1, (bits ushr 14 and 0x3FFF) + 1)
            }
            "VP8 " -> {
                source.skip(3)
                if (source.readByteString(3) != "9d012a".decodeHex()) return null
                val width = source.readShortLe().toInt() and 0x3FFF
                ImageHeader(ImageHeader.WEBP, width, source.readShortLe().toInt() and 0x3FFF)
            }
            else -> null
        }
    }

    private class Chunk(val type: String, val at: Long, val size: Long) {
        val padded get() = size + (size and 1)
    }

    private fun cleanWebp(handle: FileHandle, sink: BufferedSink): Boolean {
        fun bytes(at: Long, count: Long) = handle.source(at).buffer().use { it.readByteArray(count) }
        val end = 8 + (Buffer().write(bytes(4, 4)).readIntLe().toLong() and 0xFFFFFFFFL)
        if (end > handle.size() + 1) return false
        val chunks = ArrayList<Chunk>()
        var at = 12L
        while (at + 8 <= end) {
            val head = Buffer().write(bytes(at, 8))
            val chunk = Chunk(head.readUtf8(4), at + 8, head.readIntLe().toLong() and 0xFFFFFFFFL)
            at = chunk.at + chunk.padded
            if (chunk.at + chunk.size > end || chunks.size > MAX_CHUNKS || (chunk.type == "VP8X" && chunk.size != 10L)) return false
            chunks += chunk
        }
        if (chunks.none { it.type in WebpPictures }) return false
        val orientation = chunks.firstOrNull { it.type == "EXIF" && it.size <= MAX_EXIF }?.let {
            val exif = Buffer().write(bytes(it.at, it.size)).readByteString()
            orientationOf(if (exif.startsWith(ExifStart)) exif.substring(6) else exif)
        } ?: 1
        val kept = chunks.filter { it.type in WebpChunks }
        val exif = if (orientation > 1 && kept[0].type == "VP8X") tiffWith(orientation) else null
        sink.write(Riff).writeIntLe((4 + kept.sumOf { 8 + it.padded } + if (exif == null) 0 else 8 + exif.size).toInt()).write(Webp)
        for (chunk in kept) {
            sink.writeUtf8(chunk.type).writeIntLe(chunk.size.toInt())
            handle.source(chunk.at).buffer().use { source ->
                if (chunk.type == "VP8X") {
                    val flags = source.readByte().toInt() and (WEBP_EXIF or WEBP_XMP).inv()
                    sink.writeByte(if (exif == null) flags else flags or WEBP_EXIF)
                    sink.write(source, chunk.size - 1)
                } else {
                    sink.write(source, chunk.size)
                }
            }
            if (chunk.padded != chunk.size) sink.writeByte(0)
        }
        if (exif != null) sink.writeUtf8("EXIF").writeIntLe(exif.size).write(exif)
        return true
    }

    private fun orientationOf(tiff: ByteString): Int {
        if (tiff.size < 14) return 1
        val little = tiff[0] == 'I'.code.toByte()
        fun byte(at: Int) = tiff[at].toInt() and 255
        fun word(at: Int) = if (little) byte(at) or (byte(at + 1) shl 8) else (byte(at) shl 8) or byte(at + 1)
        fun long(at: Int) = if (little) word(at) or (word(at + 2) shl 16) else (word(at) shl 16) or word(at + 2)
        val first = long(4)
        if (first < 8 || first > tiff.size - 2) return 1
        for (i in 0 until word(first)) {
            val at = first + 2 + i * 12
            if (at + 12 > tiff.size) return 1
            if (word(at) == 0x112) return word(at + 8).takeIf { it in 1..8 } ?: 1
        }
        return 1
    }

    private fun tiffWith(orientation: Int) = "4d4d002a00000008000101120003000000010000000000000000".decodeHex().toByteArray().also { it[19] = orientation.toByte() }

    private companion object {
        val JpegStart = "ffd8ff".decodeHex()
        val PngStart = "89504e470d0a1a0a".decodeHex()
        val Riff = "RIFF".encodeUtf8()
        val Webp = "WEBP".encodeUtf8()
        val ExifStart = "Exif\u0000\u0000".encodeUtf8()
        val PngChunks = setOf(
            "IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA", "cHRM", "sRGB", "iCCP", "sBIT", "bKGD", "cICP", "mDCV", "cLLI", "acTL", "fcTL", "fdAT",
        )
        val WebpPictures = setOf("VP8 ", "VP8L", "ANMF")
        val WebpChunks = WebpPictures + setOf("VP8X", "ALPH", "ANIM", "ICCP")
        const val WEBP_EXIF = 8
        const val WEBP_XMP = 4
        const val MAX_EXIF = 1L shl 20
        const val MAX_CHUNKS = 10_000
    }
}
