package np.com.manjultamrakar.collector.links

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okio.IOException
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

class LinkServiceTest {
    private val files = FakeFileSystem()
    private val from = "/from".toPath()
    private val to = "/to".toPath()

    private class Server : HttpTransport {
        val id = "s".repeat(43)
        val owner = "f".repeat(64)
        val chunks = HashMap<Int, ByteArray>()
        var size = 0L
        var published = false
        var removed = false
        var before: suspend (HttpRequest) -> HttpAnswer? = { null }

        override suspend fun send(request: HttpRequest): HttpAnswer {
            before(request)?.let { return it }
            val path = request.url.removePrefix("https://x.test/api/shares").trim('/').split('/')
            fun ok(body: String = "{}") = HttpAnswer(200, body.encodeToByteArray())
            if (request.url.endsWith("/shares")) {
                size = Regex("\"bytes\":(\\d+)").find(request.body!!.decodeToString())!!.groupValues[1].toLong()
                return HttpAnswer(201, """{"id":"$id","owner":"$owner","expires":9,"chunks":${count()},"new":1}""".encodeToByteArray())
            }
            if (request.method != "GET") assertEquals(owner, request.bearer)
            return when {
                request.method == "DELETE" -> ok().also { removed = true }
                request.method == "PUT" -> ok().also { chunks[path[2].toInt()] = request.body!! }
                path.getOrNull(1) == "publish" -> if (published) HttpAnswer(409, ByteArray(0)) else ok().also { published = true }
                path.size == 1 -> ok("""{"bytes":$size,"chunks":${count()},"expires":9}""")
                else -> HttpAnswer(200, chunks.getValue(path[2].toInt()))
            }
        }

        private fun count() = (size + CHUNK + SEAL - 1) / (CHUNK + SEAL)
    }

    private val server = Server()
    private val service = LinkService("https://x.test", files, server)

    private fun content(size: Int) = ByteArray(size) { (it * 31).toByte() }.also { files.write(from) { write(it) } }

    @Test fun whatIsPublishedCanBeDownloaded() = runTest {
        for (size in listOf(1, CHUNK - 1, CHUNK, CHUNK + 1, 2 * CHUNK + 77)) {
            server.published = false
            server.chunks.clear()
            val body = content(size)
            val link = service.publish(from, 7)
            assertEquals(server.size, server.chunks.values.sumOf { it.size.toLong() })
            service.download(link.address, to)
            assertContentEquals(body, files.read(to) { readByteArray() })
        }
        assertFalse(server.removed)
    }

    @Test fun shortFailuresAreTriedAgain() = runTest {
        var failures = 0
        server.before = { r -> if (r.method == "PUT" && failures++ < 3) throw IOException("lost") else null }
        content(10)
        service.publish(from, 7)
        assertTrue(server.published)
    }

    @Test fun aLostAnswerToPublishingIsNotAFailure() = runTest {
        var lost = false
        server.before = { r -> if (r.url.endsWith("/publish") && !lost) { lost = true; server.published = true; throw IOException("lost") } else null }
        content(10)
        service.publish(from, 7)
    }

    @Test fun failedAndCancelledUploadsAreRemoved() = runTest {
        content(10)
        server.before = { r -> if (r.method == "PUT") HttpAnswer(400, ByteArray(0)) else null }
        assertEquals(LinkProblem.UNEXPECTED, assertFailsWith<LinkException> { service.publish(from, 7) }.problem)
        assertTrue(server.removed)

        server.removed = false
        server.before = { r -> if (r.method == "PUT") awaitCancellation() else null }
        val job = launch { service.publish(from, 7) }
        runCurrent()
        job.cancelAndJoin()
        assertTrue(server.removed)
    }

    @Test fun refusalsAreExplained() = runTest {
        content(10)
        for ((status, problem) in listOf(413 to LinkProblem.TOO_LARGE, 429 to LinkProblem.BUSY, 507 to LinkProblem.FULL, 503 to LinkProblem.BUSY)) {
            server.before = { HttpAnswer(status, ByteArray(0)) }
            assertEquals(problem, assertFailsWith<LinkException> { service.publish(from, 7) }.problem)
        }
        server.before = { HttpAnswer(404, ByteArray(0)) }
        service.revoke(server.id, server.owner)
        assertEquals(LinkProblem.GONE, assertFailsWith<LinkException> { service.download(LinkAddress(server.id, LinkSeal.newSecret()), to) }.problem)
    }

    @Test fun theWrongKeyOpensNothing() = runTest {
        content(10)
        service.publish(from, 7)
        assertEquals(LinkProblem.WRONG_KEY, assertFailsWith<LinkException> { service.download(LinkAddress(server.id, LinkSeal.newSecret()), to) }.problem)
    }
}
