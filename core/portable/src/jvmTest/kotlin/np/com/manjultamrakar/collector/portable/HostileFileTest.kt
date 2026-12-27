package np.com.manjultamrakar.collector.portable

import java.io.RandomAccessFile
import kotlin.test.*
import np.com.manjultamrakar.collector.model.*
import okio.Buffer
import okio.FileSystem
import okio.Path

class HostileFileTest {
    private val here = Library("here")
    private val there = Library("there")
    private val photo = here.keep(Library.jpeg(40, 20))
    private val id = here.documents.create("Trip", DocumentAppearance()).also {
        here.apply(it, ElementsAdded(listOf(
            element("p", PhotoType, PhotoType.encode(PhotoContent(photo, 40, 20))),
            creative("t", TextContent("hello")), creative("l", LinkContent("https://example.com")),
            creative("s", StrokeContent(listOf(1f, 2f, 3f, 4f))),
        )))
        here.apply(it, ElementsTransformed(listOf(TransformChange("t", element("t", PhotoType, PhotoType.encode(PhotoContent(photo, 1, 1))).transform, ElementTransform(1.0, 2.0, 3.0, 4.0)))))
    }
    private val good = here.share(id)
    private val withHistory = here.share(id, history = true)

    @AfterTest fun tearDown() { here.delete(); there.delete() }

    private fun refused(problem: PortableProblem, detail: String? = null, name: String = "document.json", from: Path = good, change: (String) -> String) =
        there.refuses(from.edited(name) { before -> change(before).also { assertNotEquals(before, it) } }, problem, detail)

    @Test fun rezippingByAnotherToolIsAccepted() { assertEquals(4, there.receive(good.edited { it["__MACOSX/x"] = byteArrayOf(1) }).elements.size) }

    @Test fun pathsThatLeaveTheFolderAreRefused() {
        for (name in listOf("../evil", "assets/../../evil", "/etc/evil", "a\\..\\evil", "C:evil", "assets//x", "./x")) {
            there.refuses(good.edited { it[name] = byteArrayOf(1) }, PortableProblem.UNSAFE, "path")
        }
    }

    @Test fun bombsAreRefused() {
        val zeros = ByteArray(5 shl 20)
        there.refuses(good.edited { it["assets/" + sha(zeros)] = zeros }, PortableProblem.UNSAFE, "ratio")
        there.refuses(good.edited { files -> repeat(30) { files["x$it"] = byteArrayOf(1) } }, PortableProblem.TOO_LARGE, "entries", PortableLimits(entries = 20))
        there.refuses(good, PortableProblem.TOO_LARGE, "entry", PortableLimits(entryBytes = 100))
        there.refuses(good, PortableProblem.TOO_LARGE, "total", PortableLimits(totalBytes = 500))
        there.refuses(good, PortableProblem.TOO_LARGE, "archive", PortableLimits(archiveBytes = 500))
        there.refuses(good, PortableProblem.TOO_LARGE, "json", PortableLimits(documentBytes = 50))
    }

    @Test fun sizesThatLieAreRefused() {
        val lying = good.edited { it["document.json"] = it.getValue("document.json") }
        RandomAccessFile(lying.toFile(), "rw").use { file ->
            val bytes = ByteArray(file.length().toInt()).also(file::readFully)
            val name = "document.json".encodeToByteArray()
            val at = bytes.indices.last { i -> i + name.size <= bytes.size && name.indices.all { bytes[i + it] == name[it] } }
            file.seek(at - 46L + 24)
            file.write(byteArrayOf(9, 0, 0, 0))
        }
        there.refuses(lying, PortableProblem.UNSAFE, "size")
    }

    @Test fun overlappingEntriesAreRefused() {
        val bytes = Buffer()
        val writer = here.root / "overlap"
        ZipWriter(FileSystem.SYSTEM.openReadWrite(writer)).use { zip ->
            zip.entry("a", false) { it.writeUtf8("x".repeat(100)) }
            zip.entry("b", false) { it.writeUtf8("y") }
            zip.finish()
        }
        FileSystem.SYSTEM.read(writer) { readAll(bytes) }
        val raw = bytes.readByteArray()
        val second = raw.size - 22 - 47
        for (i in 0 until 4) raw[second + 42 + i] = if (i == 0) 5 else 0
        FileSystem.SYSTEM.write(writer) { write(raw) }
        there.refuses(writer, PortableProblem.UNSAFE, "overlap")
    }

    @Test fun truncatedFilesAreRefusedAtEveryLength() {
        val bytes = FileSystem.SYSTEM.read(good) { readByteArray() }
        val cut = here.root / "cut"
        for (size in listOf(0, 3, 21, 60, bytes.size / 3, bytes.size / 2, bytes.size - 30, bytes.size - 1)) {
            FileSystem.SYSTEM.write(cut) { write(bytes, 0, size) }
            there.refuses(cut, if (size < 22) PortableProblem.NOT_COLLECTOR else PortableProblem.DAMAGED)
        }
    }

    @Test fun flippedBytesNeverCrash() {
        val bytes = FileSystem.SYSTEM.read(withHistory) { readByteArray() }
        val broken = here.root / "broken"
        val random = kotlin.random.Random(4)
        repeat(400) {
            val copy = bytes.copyOf()
            repeat(1 + it % 3) { copy[random.nextInt(copy.size)] = random.nextInt().toByte() }
            FileSystem.SYSTEM.write(broken) { write(copy) }
            try { there.receive(broken) } catch (_: PortableException) { }
        }
    }

    @Test fun otherFilesAreNotCollections() {
        val text = here.root / "text"
        FileSystem.SYSTEM.write(text) { writeUtf8("just some text that is long enough to read") }
        there.refuses(text, PortableProblem.NOT_COLLECTOR)
        there.refuses(rezip(mapOf("word/document.xml" to byteArrayOf(1)), here.root / "docx"), PortableProblem.NOT_COLLECTOR)
        refused(PortableProblem.NOT_COLLECTOR, name = "manifest.json") { it.replace("\"collector\"", "\"other\"") }
    }

    @Test fun newerVersionsAreNamedAsSuch() {
        refused(PortableProblem.NEWER, name = "manifest.json") { it.replace("\"version\":1", "\"version\":2") }
        refused(PortableProblem.NEWER, name = "manifest.json") { """{"format":"collector","version":7,"elements":"new shape"}""" }
        refused(PortableProblem.NEWER, "operation", "history/operations.jsonl", withHistory) { it.replaceFirst("\"id\":\"o1\"", "\"id\":\"o1\",\"version\":9") }
    }

    @Test fun wrongHashesAreRefused() {
        there.refuses(good.edited { it["assets/$photo"] = it.getValue("assets/$photo").also { b -> b[b.size / 2] = (b[b.size / 2] + 1).toByte() } }, PortableProblem.DAMAGED, "hash")
        there.refuses(good.edited { it.remove("assets/$photo") }, PortableProblem.DAMAGED, "asset_missing")
    }

    @Test fun malformedJsonIsRefused() {
        refused(PortableProblem.DAMAGED, "json") { it.dropLast(5) }
        refused(PortableProblem.DAMAGED, "json") { "[]" }
        refused(PortableProblem.UNSAFE, "depth") { "[".repeat(100_000) }
        refused(PortableProblem.DAMAGED, "content") { it.replace("\"text\":\"hello\"", "\"text\":{}") }
        refused(PortableProblem.DAMAGED, "json", "history/operations.jsonl", withHistory) { it.replaceFirst("\"type\":\"added\"", "\"type\":\"exploded\"") }
    }

    @Test fun tooManyPiecesOrStepsAreRefused() {
        there.refuses(good, PortableProblem.TOO_LARGE, "elements", PortableLimits(elements = 3))
        there.refuses(withHistory, PortableProblem.TOO_LARGE, "operations", PortableLimits(operations = 1))
        there.refuses(withHistory, PortableProblem.TOO_LARGE, "replay", PortableLimits(replaySteps = 3))
    }

    @Test fun invalidReferencesAreRefused() {
        refused(PortableProblem.DAMAGED, "asset_reference") { it.replace("\"assetId\":\"$photo\"", "\"assetId\":\"${"a".repeat(64)}\"") }
        refused(PortableProblem.DAMAGED, "asset_reference") { it.replace("\"assetId\":\"$photo\"", "\"assetId\":\"../../databases/collector.db\"") }
        refused(PortableProblem.DAMAGED, "assets") { it.replace("\"assets\":[{\"id\":\"$photo\"", "\"assets\":[{\"id\":\"../x\"") }
        refused(PortableProblem.DAMAGED, "element_id") { it.replace("\"id\":\"e000002\"", "\"id\":\"e000001\"") }
        refused(PortableProblem.DAMAGED, "element_reference", "history/operations.jsonl", withHistory) {
            it.lines().toMutableList().also { l -> l[1] = l[1].replace(Regex("\"id\":\"e\\d+\""), "\"id\":\"e999999\"") }.joinToString("\n")
        }
        refused(PortableProblem.DAMAGED, "operation_target", "history/operations.jsonl", withHistory) { it.replaceFirst("\"id\":\"o1\"", "\"id\":\"o1\",\"targetId\":\"o9\"") }
        refused(PortableProblem.DAMAGED, "history_mismatch", from = withHistory) { it.replace("hello", "other") }
    }

    @Test fun absurdNumbersAreRefused() {
        for (bad in listOf("1e999", "-1e300", "1e14", "NaN")) {
            val name = if (bad == "1e999" || bad == "NaN") PortableProblem.DAMAGED else PortableProblem.UNSAFE
            refused(name) { it.replaceFirst(Regex("\"x\":[-0-9.E]+"), "\"x\":$bad") }
        }
        refused(PortableProblem.UNSAFE, "transform") { it.replaceFirst(Regex("\"width\":100.0"), "\"width\":0.0") }
        refused(PortableProblem.UNSAFE, "transform") { it.replaceFirst(Regex("\"scale\":1.7"), "\"scale\":-1.7") }
        refused(PortableProblem.UNSAFE, "opacity") { it.replaceFirst("\"opacity\":0.35", "\"opacity\":35") }
        refused(PortableProblem.UNSAFE, "content") { it.replace("\"text\":\"hello\"", "\"text\":\"hello\",\"weight\":5000") }
        refused(PortableProblem.UNSAFE, "content") { it.replace("\"text\":\"hello\"", "\"text\":\"hello\",\"size\":1e30") }
        refused(PortableProblem.DAMAGED, "content") { it.replace("\"points\":[1.0", "\"points\":[1e999") }
        refused(PortableProblem.UNSAFE, "content") { it.replace("\"points\":[1.0,", "\"points\":[") }
    }

    @Test fun onlyWebLinksAreAccepted() {
        for (url in listOf("javascript:alert(1)", "file:///data/x", "intent://x.y#Intent;end", "content://a.b/c", "http://", "HTTPS://a b.com")) {
            refused(PortableProblem.UNSAFE, "content") { it.replace("https://example.com", url) }
        }
    }

    private fun withPicture(bytes: ByteArray, mime: String, width: Int, height: Int) = good.edited { files ->
        files.remove("assets/$photo")
        files["assets/" + sha(bytes)] = bytes
        files["document.json"] = files.getValue("document.json").decodeToString().replace(photo, sha(bytes))
            .replace(Regex("\"mime\":\"image/jpeg\",\"width\":40,\"height\":20,\"bytes\":\\d+"), "\"mime\":\"$mime\",\"width\":$width,\"height\":$height,\"bytes\":${bytes.size}")
            .encodeToByteArray()
    }

    @Test fun hugeAndUnreadablePicturesAreRefused() {
        val huge = Library.png(10, 10).also { png -> for (at in listOf(16, 20)) { png[at + 1] = 1; png[at + 2] = 0x11 } }
        there.refuses(withPicture(huge, "image/png", 69898, 69898), PortableProblem.TOO_LARGE, "image_size")
        there.refuses(withPicture("<svg/>".encodeToByteArray(), "image/png", 1, 1), PortableProblem.UNSAFE, "image_type")
        val half = Library.png(30, 30).copyOf(40)
        there.refuses(withPicture(half, "image/png", 31, 30), PortableProblem.DAMAGED, "image_header")
        assertEquals(4, there.receive(withPicture(Library.png(30, 30), "image/png", 30, 30)).elements.size)
    }

    @Test fun titlesAreCleaned() {
        val file = good.edited("document.json") { it.replace("Trip", "\\u202Eevil\\n\\u0007 name") }
        assertEquals("evil name", there.receive(file).title)
        refused(PortableProblem.UNSAFE, "title") { it.replace("Trip", "x".repeat(600)) }
    }

    @Test fun aFailureWhileSavingLeavesNothing() {
        val work = there.root / "work"
        val reader = PortableReader(FileSystem.SYSTEM, there.registry, "me", { java.util.UUID.randomUUID().toString() }, { 1 }) { DecodedImage(40, 20, "image/jpeg") }
        reader.read(good, work).use { found ->
            assertFails {
                there.assets.adopt(found.files.map { np.com.manjultamrakar.collector.storage.StagedAsset(it.id, it.path, np.com.manjultamrakar.collector.storage.ImageInfo(40, 20, it.mime)) }) {
                    there.documents.receive(found.start) { apply -> found.forEach { apply(it); error("disk full") } }
                }
            }
        }
        assertTrue(there.documents.summaries().isEmpty())
        assertEquals(0, there.documents.operationCount(id))
        assertFalse(FileSystem.SYSTEM.exists(there.assets.original(photo)))
        assertEquals(0, there.assets.storedBytes())
    }

    @Test fun strangersAreKeptWithTheirPictures() {
        val file = good.edited("document.json") { it.replace("\"type\":\"photo\",\"version\":1", "\"type\":\"photo\",\"version\":3") }
        val got = there.receive(file)
        val stranger = got.elements.values.single { it.schemaVersion == 3 }
        assertTrue(photo in stranger.content.toString())
        assertTrue(FileSystem.SYSTEM.exists(there.assets.original(photo)))
        assertFalse(unzip(there.share(got.id)).keys.any { it.startsWith("assets/") })
        assertTrue(unzip(there.share(got.id, originals = true)).keys.any { it.startsWith("assets/") })
    }
}
