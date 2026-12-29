package np.com.manjultamrakar.collector.storage

import np.com.manjultamrakar.collector.analytics.AnalyticsEvent
import np.com.manjultamrakar.collector.analytics.Level
import np.com.manjultamrakar.collector.model.*
import np.com.manjultamrakar.collector.storage.db.CollectorDatabase
import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.nio.file.Files
import kotlin.test.*

class StorageTest {
    private val dir = Files.createTempDirectory("collector").toFile()
    private val registry = ElementRegistry(BuiltInTypes)
    private var clock = 1_000L
    private lateinit var db: CollectorDatabase
    private lateinit var store: DocumentStore
    private lateinit var assets: AssetStore

    private fun restart() {
        db = DatabaseFactory(dir.path).collector()
        store = DocumentStore(db, registry, now = { clock++ })
        assets = AssetStore(db, FileSystem.SYSTEM, dir.toOkioPath() / "assets", now = { clock++ })
    }

    @BeforeTest fun setUp() = restart()
    @AfterTest fun tearDown() { dir.deleteRecursively() }

    private fun photo(id: String, asset: String = "hash") = CanvasElement(
        id, "photo", 1, ElementTransform(1e9 + 0.125, -3.5, 100.0, 50.0), 1.0,
        PhotoType.encode(PhotoContent(asset, 100, 50)), createdAt = 1, modifiedAt = 1,
    )

    private fun DocumentStore.edit(state: DocumentState, payload: OperationPayload, role: OperationRole = OperationRole.EDIT, target: String? = null): DocumentState {
        val op = operation(state, payload, role, target)
        return OperationReducer.reduce(state, op).also { append(op, it) }.state
    }

    @Test fun everythingSurvivesARestart() {
        val id = store.create("Trip", DocumentAppearance(theme = "matcha"))
        var state = store.open(id)!!.state
        state = store.edit(state, ElementsAdded(listOf(photo("a"), photo("b"))))
        val a = state.elements.getValue("a")
        state = store.edit(state, ElementsTransformed(listOf(TransformChange("a", a.transform, a.transform.copy(rotation = 33.3)))))
        store.saveViewport(id, Viewport(1e9, -4.0, 2.5))
        restart()
        val opened = store.open(id)!!
        assertEquals(state, opened.state)
        assertEquals(Viewport(1e9, -4.0, 2.5), opened.viewport)

        val (op, payload) = opened.history.nextUndo()!!
        val undone = store.edit(opened.state, payload, OperationRole.UNDO, op.id)
        assertEquals(0.0, undone.elements.getValue("a").transform.rotation)
    }

    @Test fun logRebuildsTheSavedProjectionAcrossCheckpoints() {
        val id = store.create("Long", DocumentAppearance())
        var state = store.open(id)!!.state
        val snapshots = ArrayList<DocumentState>()
        repeat(450) { i ->
            state = store.edit(state, ElementsAdded(listOf(photo("e$i"))))
            snapshots += state
        }
        assertTrue(db.collectorQueries.latestCheckpointSeq(id, Long.MAX_VALUE).executeAsOne().max!! > 0)
        restart()
        assertEquals(state, store.rebuild(id))
        assertEquals(store.open(id)!!.state, store.rebuild(id))
        assertEquals(snapshots[99], store.rebuild(id, upTo = 100))
    }

    @Test fun hugeOperationIsSplitAndRestored() {
        val id = store.create("Big", DocumentAppearance())
        val state = store.edit(store.open(id)!!.state, ElementsAdded(List(5_000) { photo("e$it") }))
        val longest = db.collectorQueries.operationParts(id, 0, 0).executeAsList()
        assertTrue(longest.size > 1 && longest.all { it.data_.length <= DocumentStore.PART })
        restart()
        assertEquals(state, store.rebuild(id))
    }

    @Test fun appendingTwiceIsHarmless() {
        val id = store.create("Once", DocumentAppearance())
        val state = store.open(id)!!.state
        val op = store.operation(state, ElementsAdded(listOf(photo("a"))))
        val result = OperationReducer.reduce(state, op)
        store.append(op, result)
        store.append(op, result)
        assertEquals(1, store.operationCount(id))
    }

    @Test fun failedAppendLeavesNothingBehind() {
        val ghost = DocumentState("missing", "x")
        val op = store.operation(ghost, ElementsAdded(listOf(photo("a"))))
        assertFails { store.append(op, OperationReducer.reduce(ghost, op)) }
        assertEquals(0, store.operationCount("missing"))
        assertTrue(db.collectorQueries.elements("missing").executeAsList().isEmpty())
    }

    @Test fun duplicateIsIndependent() {
        val id = store.create("One", DocumentAppearance())
        store.edit(store.open(id)!!.state, ElementsAdded(listOf(photo("a"))))
        val copy = store.duplicate(id, "Two")!!
        store.delete(id)
        assertEquals(1, store.open(copy)!!.state.elements.size)
        assertEquals(store.open(copy)!!.state, store.rebuild(copy))
        assertNull(store.open(id))
        assertEquals(0, store.operationCount(id))
    }

    @Test fun identicalFilesAreStoredOnce() {
        val info = { _: okio.Path -> ImageInfo(4, 2, "image/png") }
        val first = assets.import(Buffer().writeUtf8("pixels"), info)!!
        val second = assets.import(Buffer().writeUtf8("pixels"), info)!!
        assertEquals(first.id, second.id)
        assertTrue(first.isNew && !second.isNew)
        assertNull(assets.import(Buffer().writeUtf8("text")) { null })
        assertEquals(1, FileSystem.SYSTEM.list(dir.toOkioPath() / "assets" / "originals").size)
    }

    @Test fun assetsOfDeletedElementsStayUntilTheDocumentGoes() {
        val asset = assets.import(Buffer().writeUtf8("pixels")) { ImageInfo(4, 2, "image/png") }!!
        val id = store.create("Keep", DocumentAppearance())
        var state = store.edit(store.open(id)!!.state, ElementsAdded(listOf(photo("a", asset.id))))
        state = store.edit(state, ElementsRemoved(listOf(state.elements.getValue("a"))))
        assertTrue(state.elements.isEmpty())
        clock += AssetStore.GRACE_MS * 2
        assertEquals(0, assets.collectOrphans())
        store.delete(id)
        assertEquals(1, assets.collectOrphans())
        assertFalse(FileSystem.SYSTEM.exists(assets.original(asset.id)))
    }

    @Test fun recutStickersKeepWhatUndoNeeds() {
        fun asset(text: String) = assets.import(Buffer().writeUtf8(text)) { ImageInfo(4, 2, "image/png") }!!.id
        val source = asset("photo"); val mask = asset("mask"); val old = asset("old"); val new = asset("new"); val stray = asset("stray")
        fun content(cut: String) = StickerType.encode(StickerContent(cut, 4, 2, source, 4, 2, mask, CropRect(.0, .0, 1.0, 1.0)))
        val id = store.create("Stickers", DocumentAppearance())
        val before = photo("a", source)
        val sticker = before.copy(type = StickerType.name, content = content(old))
        var state = store.edit(store.open(id)!!.state, ElementsAdded(listOf(before)))
        state = store.edit(state, ElementsReplaced(listOf(before), listOf(sticker)))
        state = store.edit(state, ContentChanged(listOf(ContentChange("a", content(old), content(new)))))
        assets.saveDerivative(stray, "outline", byteArrayOf(1))
        assertEquals(state, store.rebuild(id))
        restart()
        assertEquals(state, store.open(id)!!.state)
        clock += AssetStore.GRACE_MS * 2
        assertEquals(1, assets.collectOrphans())
        assertFalse(FileSystem.SYSTEM.exists(assets.derivative(stray, "outline")))
        for (kept in listOf(source, mask, old, new)) assertTrue(FileSystem.SYSTEM.exists(assets.original(kept)))
        store.delete(id)
        assertEquals(4, assets.collectOrphans())
    }

    @Test fun linksOutliveTheirCollectionButNotTheirExpiry() {
        val document = store.create("Trip", DocumentAppearance())
        val links = LinkStore(db) { clock }
        links.add(SavedLink("a", document, "Trip", "https://x.test", "secret", "owner", clock, clock + 100))
        store.delete(document)
        restart()
        assertEquals(listOf("a"), LinkStore(db) { clock }.all().map { it.id })
        clock += 200
        assertTrue(LinkStore(db) { clock }.all().isEmpty())
        clock -= 200
        assertTrue(LinkStore(db) { clock }.all().isEmpty())
    }

    @Test fun aLinkLeadsToItsCopyUntilThatIsTrashedOrDeleted() {
        val first = store.create("Trip", DocumentAppearance())
        LinkStore(db).rememberCopy("a", first)
        restart()
        assertEquals(first, LinkStore(db).copyFrom("a")?.documentId)
        assertNull(LinkStore(db).copyFrom("b"))
        store.setTrashed(first, true)
        assertNull(LinkStore(db).copyFrom("a"))
        val second = store.create("Trip", DocumentAppearance())
        LinkStore(db).rememberCopy("a", second)
        assertEquals(second, LinkStore(db).copyFrom("a")?.documentId)
        store.delete(second)
        assertNull(LinkStore(db).copyFrom("a"))
    }

    @Test fun analyticsAreCappedExportedAndSeparate() {
        val events = SqlAnalyticsStore(DatabaseFactory(dir.path).analytics())
        events.insert("s", List(50) { 100L + it to AnalyticsEvent("e$it", if (it == 49) Level.ERROR else Level.INFO, mapOf("n" to "$it")) })
        events.trim(maxEvents = 10, olderThan = 0)
        assertEquals(10, events.count())
        assertEquals("e49", events.recent(Level.ERROR, 5).single().event.name)
        val out = Buffer().also { events.export(it) }.readUtf8().trim().lines()
        assertEquals(10, out.size)
        assertTrue("\"name\":\"e40\"" in out.first())
        events.clear()
        assertEquals(0, events.count())
    }
}
