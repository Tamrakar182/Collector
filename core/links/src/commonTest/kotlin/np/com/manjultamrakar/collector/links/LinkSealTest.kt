package np.com.manjultamrakar.collector.links

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import okio.ByteString.Companion.toByteString

class LinkSealTest {
    private val id = "A".repeat(43)
    private val secret = ByteArray(32) { it.toByte() }.toByteString()
    private val seal = LinkSeal(id, secret, LinkSeal.DOCUMENT)
    private val plain = "Namaste".encodeToByteArray()

    @Test fun matchesWhatTheBrowserViewerMakes() {
        val sealed = seal.seal(3, true, plain, ByteArray(12) { (100 + it).toByte() })
        assertEquals("6465666768696a6b6c6d6e6f4b9d131deea6268f556cc0f77f66229912098abd4d11c2", sealed.toByteString().hex())
    }

    @Test fun opensOnlyInItsPlaceWithItsKey() {
        val sealed = seal.seal(0, false, plain)
        assertContentEquals(plain, seal.open(0, false, sealed))
        assertNull(seal.open(1, false, sealed))
        assertNull(seal.open(0, true, sealed))
        assertNull(LinkSeal("B".repeat(43), secret, LinkSeal.DOCUMENT).open(0, false, sealed))
        assertNull(LinkSeal(id, LinkSeal.newSecret(), LinkSeal.DOCUMENT).open(0, false, sealed))
        assertNull(seal.open(0, false, sealed.also { it[15] = (it[15] + 1).toByte() }))
        assertNull(seal.open(0, false, ByteArray(5)))
    }

    @Test fun sealingTwiceLooksDifferent() = assertNotEquals(seal.seal(0, true, plain).toList(), seal.seal(0, true, plain).toList())

    @Test fun addressesSurviveBeingWrittenAndPasted() {
        val server = "https://collector.test"
        val link = LinkAddress(id, secret).on(server)
        val read = LinkAddress.parse("Look at this! $link \n", server)
        assertEquals(id, read?.id)
        assertEquals(secret, read?.secret)
        for (bad in listOf("", link.substringBefore('#'), link.dropLast(1), link + "x", link.replace("#1.", "#2."), link.replace("collector.test", "collector.test.evil.example"))) {
            assertNull(LinkAddress.parse(bad, server), bad)
        }
    }

    @Test fun onlySafeServersAreUsed() {
        assertEquals("https://a.example", LinkAddress.serverOf(" https://a.example/ "))
        assertEquals("http://localhost:8787", LinkAddress.serverOf("http://localhost:8787"))
        for (bad in listOf(null, "", "http://a.example", "http://localhost.evil.example", "ftp://a")) assertNull(LinkAddress.serverOf(bad))
    }
}
