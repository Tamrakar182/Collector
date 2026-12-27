package np.com.manjultamrakar.collector.portable

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import okio.Buffer
import okio.IOException
import okio.buffer
import okio.use

class DeflateTest {
    private fun packed(plain: ByteArray) = Buffer().also { out -> deflating(out, 6).buffer().use { it.write(plain) } }

    @Test fun whatIsPackedUnpacks() {
        for (size in listOf(0, 1, 9_000, 400_000)) {
            val plain = ByteArray(size) { (it / 7 % 50).toByte() } + Random(size).nextBytes(size / 3)
            assertContentEquals(plain, inflating(packed(plain)).buffer().use { it.readByteArray() })
        }
    }

    @Test fun damageIsNoticed() {
        val whole = packed(ByteArray(50_000) { (it % 251).toByte() }).readByteArray()
        assertTrue(whole.size < 5_000)
        assertFailsWith<IOException> { inflating(Buffer().write(whole, 0, whole.size / 2)).buffer().use { it.readByteArray() } }
        assertFailsWith<IOException> { inflating(Buffer().write(ByteArray(100) { -1 })).buffer().use { it.readByteArray() } }
    }
}
