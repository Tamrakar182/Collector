package np.com.manjultamrakar.collector.portable

enum class PortableProblem { NOT_COLLECTOR, DAMAGED, UNSAFE, NEWER, TOO_LARGE, MISSING_FILE, BROKEN_HISTORY }

class PortableException(val problem: PortableProblem, val detail: String, cause: Throwable? = null) : Exception("$problem $detail", cause)

internal fun fail(problem: PortableProblem, detail: String, cause: Throwable? = null): Nothing = throw PortableException(problem, detail, cause)

data class PortableLimits(
    val archiveBytes: Long = 2L shl 30,
    val entries: Int = 20_000,
    val entryBytes: Long = 256L shl 20,
    val totalBytes: Long = 3L shl 30,
    val ratio: Long = 200,
    val ratioFreeBytes: Long = 1L shl 20,
    val manifestBytes: Long = 64L shl 10,
    val documentBytes: Long = 32L shl 20,
    val historyBytes: Long = 256L shl 20,
    val operationBytes: Long = 32L shl 20,
    val operations: Int = 100_000,
    val replaySteps: Long = 200_000_000,
    val elements: Int = 50_000,
    val jsonDepth: Int = 40,
    val imageSide: Int = 20_000,
    val jpegPixels: Long = 220_000_000,
    val otherPixels: Long = 64_000_000,
)
