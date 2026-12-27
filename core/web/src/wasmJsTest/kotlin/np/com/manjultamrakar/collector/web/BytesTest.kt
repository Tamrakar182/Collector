package np.com.manjultamrakar.collector.web

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals

class BytesTest {
    @Test fun bytesSurviveTheTrip() {
        for (size in listOf(0, 1, 3, 4, 5, 65_535, 65_536, 65_537, 200_003)) {
            val bytes = Random(size).nextBytes(size)
            assertContentEquals(bytes, bytes.toJs().toKotlin())
        }
    }

    @Test fun blobsAreReadAtOnce() {
        val bytes = ByteArray(70_000) { it.toByte() }
        assertContentEquals(bytes, bytes.toBlob().readNow())
    }
}
