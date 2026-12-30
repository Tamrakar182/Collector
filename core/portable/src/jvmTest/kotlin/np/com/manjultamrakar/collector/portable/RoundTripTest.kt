package np.com.manjultamrakar.collector.portable

import kotlin.test.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import np.com.manjultamrakar.collector.model.*
import np.com.manjultamrakar.collector.storage.newId
import okio.Buffer
import okio.FileSystem

class RoundTripTest {
    private val here = Library("here")
    private val there = Library("there")
    private val look = DocumentAppearance("matcha", 0xFF102030, CanvasPattern.GRID, CoverShape.GEM, ShapeKind.BURST)

    @AfterTest fun tearDown() { here.delete(); there.delete() }

    private val photo = here.keep(Library.jpeg(40, 20))
    private val source = here.keep(Library.jpeg(41, 21))
    private val cut = here.keep(Library.png(12, 9))
    private val mask = here.keep(Library.png(41, 21))

    private val sticker = StickerContent(cut, 12, 9, source, 41, 21, mask, CropRect(.1, .2, .7, .9), style = StickerStyle(StickerFinish.HOLO, width = .7f, shadow = .3f))

    private fun photoOf(asset: String, id: String = newId(), visible: Boolean = true) =
        element(id, PhotoType, PhotoType.encode(PhotoContent(asset, 40, 20)), visible = visible)

    private fun everything(): List<CanvasElement> {
        val text = creative("b-text", TextContent("e000001 hello\n\"quoted\" 🙂", 31f, 900, TextVoice.WIDE, TextPlacement.END, 0xFF112233, 0x80FFFFFF), 3.0, "group")
        return listOf(
            photoOf(photo, "z-photo").copy(z = -2.0, locked = true), text,
            element("a-sticker", StickerType, StickerType.encode(sticker), 3.0, "group"),
            creative("c-note", NoteContent("milk", placement = TextPlacement.CENTER), 3.0, "other"),
            creative("d-shape", ShapeContent(ShapeKind.HEART, null, false, 9f), .5),
            creative("e-line", LineContent(0xFF000000, 4f, true, false, true, .4f, "b-text", "z-photo"), 8.0),
            creative("f-tape", TapeContent(0xFFABCDEF, TapePattern.CHECKS, false), 9.0),
            creative("g-stroke", StrokeContent(listOf(-1.25f, 2f, 3.5f, 1e-3f), PenKind.HIGHLIGHTER, 0xFF00FF00, 18f), 10.0),
            creative("h-link", LinkContent("https://example.com/a?b=c#d", "A link"), 11.0),
            creative("h-puffy", ShapeContent(ShapeKind.PUFFY), 11.5),
            creative("h-scrap", ScrapContent(ScrapKind.BOW, 0xFFE5484D), 11.6),
            creative("i-future", TextContent("x"), 12.0).copy(type = "audio", schemaVersion = 4, content = buildJsonObject {
                put("clipId", JsonPrimitive(photo)); put("nearId", JsonPrimitive("b-text")); put("note", JsonPrimitive("b-text"))
            }),
        )
    }

    private fun collection(elements: List<CanvasElement>): String {
        val id = here.documents.create("Trip", look)
        here.apply(id, ElementsAdded(elements))
        return id
    }

    private fun shape(state: DocumentState) = state.drawOrder().map { e ->
        listOf(e.type, e.schemaVersion, e.transform, e.z, e.opacity, e.visible, e.locked, e.content.filterKeys { !it.endsWith("Id") })
    }

    @Test fun everyTypeSurvivesWithItsOrderGroupsAndConnections() {
        val id = collection(everything())
        val got = there.receive(here.share(id, originals = true))
        val sent = here.documents.open(id)!!.state
        assertEquals("Trip", got.title)
        assertEquals(look, got.appearance)
        assertEquals(shape(sent), shape(got))
        assertEquals(got, there.documents.open(got.id)!!.state)
        assertEquals(got, there.documents.rebuild(got.id))
        assertTrue(got.elements.keys.none { it in sent.elements })

        val byType = got.elements.values.associateBy { it.type }
        assertNotNull(byType.getValue("text").groupId)
        assertEquals(byType.getValue("text").groupId, byType.getValue("sticker").groupId)
        assertNotEquals(byType.getValue("text").groupId, byType.getValue("note").groupId)
        assertNotEquals("group", byType.getValue("text").groupId)
        val line = LineType.decode(byType.getValue("line").content, 1)!!
        assertEquals(byType.getValue("text").id, line.startId)
        assertEquals(byType.getValue("photo").id, line.endId)
        val future = byType.getValue("audio").content
        assertEquals(JsonPrimitive(byType.getValue("text").id), future["nearId"])
        assertEquals(JsonPrimitive(photo), future["clipId"])
        assertEquals(JsonPrimitive("b-text"), future["note"])
        assertEquals(sticker, StickerType.decode(byType.getValue("sticker").content, 1))
        assertTrue(got.elements.values.all { it.contributorId == null && it.metadata.isEmpty() })
        for (asset in listOf(photo, source, cut, mask)) assertTrue(FileSystem.SYSTEM.exists(there.assets.original(asset)))
    }

    @Test fun linkCopiesCarrySmallerPhotosAndPicturesForTheBrowser() {
        val id = collection(everything())
        val small = (here.root / "small").also { FileSystem.SYSTEM.write(it) { write(Library.jpeg(20, 10)) } }
        val styled = (here.root / "styled").also { FileSystem.SYSTEM.write(it) { write(Library.png(16, 13)) } }
        val view = PortableView(mapOf("a-sticker" to PortablePicture(styled, listOf(.1f, .2f, .3f, .4f)), "deleted" to PortablePicture(styled, emptyList())), mapOf("HEART" to listOf(0f, .5f)))
        val source = PortableSource(here.documents.open(id)!!.state, "test", asset = here.assets::original, redraw = { null }, smaller = mapOf(photo to small), view = view)
        val file = here.root / "link.collector"
        PortableWriter(FileSystem.SYSTEM, here.registry).write(source, file, here.root / "work-link")

        val inside = unzip(file)
        val index = Json.parseToJsonElement(inside.getValue("view/index.json").decodeToString()).jsonObject
        val (element, picture) = index.getValue("pictures").jsonObject.entries.single()
        assertTrue("\"$element\"" in inside.getValue("document.json").decodeToString())
        assertContentEquals(Library.png(16, 13), inside.getValue(picture.jsonObject.getValue("file").jsonPrimitive.content))
        assertTrue("HEART" in index.getValue("outlines").jsonObject)

        val got = there.receive(file)
        val received = PhotoType.decode(got.elements.values.single { it.type == "photo" }.content, 1)!!
        assertEquals(20 to 10, received.pixelWidth to received.pixelHeight)
        assertFalse(FileSystem.SYSTEM.exists(there.assets.original(photo)))
    }

    @Test fun equalLayersKeepTheirOrder() {
        val elements = List(40) { i -> creative(newId(), NoteContent("$i"), 1.0) }
        val id = collection(elements)
        assertEquals(shape(here.documents.open(id)!!.state), shape(there.receive(here.share(id))))
    }

    @Test fun aSecondRoundTripAndASecondImportAreFine() {
        val id = collection(everything())
        val file = here.share(id, originals = true)
        val first = there.receive(file)
        val second = there.receive(file)
        assertNotEquals(first.id, second.id)
        assertTrue(first.elements.keys.intersect(second.elements.keys).isEmpty())
        assertEquals(shape(first), shape(here.receive(there.share(first.id, originals = true))))
    }

    @Test fun aSharedStickerTakesNothingOfItsPhotoAlong() {
        val hidden = photoOf(source, visible = false)
        val id = collection(everything() + hidden)
        here.apply(id, ElementsRemoved(listOf(here.documents.open(id)!!.state.elements.getValue("h-link"))))
        val file = here.share(id)
        val entries = unzip(file)
        assertEquals(setOf(photo, cut), entries.keys.filter { it.startsWith("assets/") }.mapTo(HashSet()) { it.removePrefix("assets/") })
        assertTrue(entries.keys.none { "history" in it })
        val document = entries.getValue("document.json").decodeToString()
        for (secret in listOf(source, mask, hidden.id, "someone", "home", "example.com", "b-text\",\"end", here.documents.actorId, id)) assertFalse(secret in document, secret)

        val got = there.receive(file)
        val content = StickerType.decode(got.elements.values.single { it.type == "sticker" }.content, 1)!!
        assertEquals(sticker.pictureId, content.pictureId)
        assertEquals(cut, content.sourceId)
        assertEquals(cut, content.maskId)
        assertEquals(content.sourceWidth to content.sourceHeight, content.cutWidth to content.cutHeight)
        assertEquals(1.0 to 1.0, content.crop.width to content.crop.height)
        val future = got.elements.values.single { it.type == "audio" }
        assertEquals(JsonPrimitive(photo), future.content["clipId"])
    }

    @Test fun connectionsToHiddenPiecesAreDropped() {
        val far = creative("far", NoteContent("secret")).copy(visible = false)
        val id = collection(listOf(far, creative("near", NoteContent("open")), creative("line", LineContent(startId = "near", endId = "far"))))
        val got = there.receive(here.share(id))
        val line = LineType.decode(got.elements.values.single { it.type == "line" }.content, 1)!!
        assertEquals(got.elements.values.single { it.type == "note" }.id, line.startId)
        assertNull(line.endId)
    }

    @Test fun historyTravelsWithDeletedPiecesAndUndoStillWorks() {
        val id = collection(everything())
        here.apply(id, DocumentRenamed("Trip", "Journey"), OperationRole.META)
        val text = here.documents.open(id)!!.state.elements.getValue("b-text")
        here.apply(id, GroupsChanged(listOf(GroupChange("b-text", "group", null))))
        here.apply(id, ContentChanged(listOf(ContentChange("b-text", text.content, TextType.encode(TextContent("new"))))))
        here.undo(id)
        here.apply(id, AttributesChanged(listOf(AttributeChange("c-note", text.attributes, text.attributes.copy(visible = false)))))
        here.apply(id, ElementsRemoved(listOf(text)))
        val got = there.receive(here.share(id, history = true))
        assertEquals("Journey", got.title)
        assertEquals(shape(here.documents.open(id)!!.state), shape(got))
        assertEquals(got, there.documents.rebuild(got.id))
        assertEquals(here.documents.operationCount(id), there.documents.operationCount(got.id))
        there.undo(got.id)
        val restored = there.documents.open(got.id)!!.state
        assertEquals(1, restored.elements.values.count { it.type == "text" })
        val line = LineType.decode(restored.elements.values.single { it.type == "line" }.content, 1)!!
        assertEquals(restored.elements.values.single { it.type == "text" }.id, line.startId)
        val log = ArrayList<String>().also { all -> there.documents.forEachOperation(got.id) { all += it } }.joinToString()
        for (old in listOf(here.documents.actorId, "someone", "\"z-photo\"", "\"group\"")) assertFalse(old in log, old)
    }

    @Test fun anEmptyCollectionWorks() {
        val id = here.documents.create("Empty", look)
        assertEquals(0, there.receive(here.share(id)).elements.size)
        assertEquals("Empty", there.receive(here.share(id, history = true)).title)
    }

    @Test fun locationIsRemovedButTheTurnIsKept() {
        val plain = Library.jpeg(40, 20)
        val exif = Buffer().writeUtf8("Exif").writeShort(0).writeUtf8("II").writeShortLe(42).writeIntLe(8).writeShortLe(2)
            .writeShortLe(0x112).writeShortLe(3).writeIntLe(1).writeIntLe(6)
            .writeShortLe(0x8825).writeShortLe(4).writeIntLe(1).writeIntLe(38).writeIntLe(0).writeUtf8("GPS HERE").readByteArray()
        val note = "Kathmandu".encodeToByteArray()
        val bytes = Buffer().write(plain, 0, 2).writeShort(0xFFE1).writeShort(exif.size + 2).write(exif)
            .writeShort(0xFFFE).writeShort(note.size + 2).write(note).write(plain, 2, plain.size - 2).writeUtf8("second picture with GPS").readByteArray()
        val id = collection(listOf(photoOf(here.keep(bytes))))
        val entries = unzip(here.share(id))
        val (name, shared) = entries.entries.single { it.key.startsWith("assets/") }
        val text = shared.decodeToString()
        assertFalse("GPS" in text || "Kathmandu" in text)
        assertEquals("assets/" + sha(shared), name)
        val kept = Buffer().write(shared, 2, 36).readByteArray()
        assertEquals("ffe100224578696600004d4d002a00000008000101120003000000010006000000000000", kept.joinToString("") { "%02x".format(it) })
        assertContentEquals(plain, shared.copyOfRange(0, 2) + shared.copyOfRange(38, shared.size))
        assertEquals(1, there.receive(here.share(id)).elements.size)
    }

    @Test fun pngAndWebpLoseTheirNotes() {
        val png = Library.png(9, 7)
        val at = 33
        val note = "Author\u0000me".encodeToByteArray()
        val withNote = Buffer().write(png, 0, at).writeInt(note.size).writeUtf8("tEXt").write(note).writeInt(0).write(png, at, png.size - at).writeUtf8("tail").readByteArray()
        val images = PortableImages(FileSystem.SYSTEM)
        fun clean(bytes: ByteArray): ByteArray? {
            val from = here.root / "from"
            val to = here.root / "to"
            FileSystem.SYSTEM.write(from) { write(bytes) }
            return if (images.withoutMetadata(from, to)) FileSystem.SYSTEM.read(to) { readByteArray() } else null
        }
        assertContentEquals(png, clean(withNote))
        val frame = Buffer().writeUtf8("VP8L").writeIntLe(5).writeByte(0x2F).writeIntLe(8 or (6 shl 14)).writeByte(0).readByteArray()
        fun webp(flags: Int, vararg extra: ByteArray): ByteArray {
            val body = Buffer().writeUtf8("WEBPVP8X").writeIntLe(10).writeByte(flags).writeByte(0).writeShort(0).writeByte(8).writeShort(0).writeByte(6).writeShort(0)
            body.write(frame)
            extra.forEach { body.write(it) }
            return Buffer().writeUtf8("RIFF").writeIntLe(body.size.toInt()).apply { writeAll(body) }.readByteArray()
        }
        assertContentEquals(webp(0x10), clean(webp(0x14, Buffer().writeUtf8("XMP ").writeIntLe(3).writeUtf8("me!").writeByte(0).readByteArray())))
        assertNull(clean("not a picture".encodeToByteArray()))
        assertNull(clean(Library.jpeg(30, 30).let { it.copyOf(it.size / 2) }))
    }

    @Test fun otherFormatsAreRedrawnAndPhotosTakeTheNewSize() {
        val id = collection(listOf(photoOf(here.keep("heic bytes".encodeToByteArray()))))
        val got = there.receive(here.share(id)).elements.values.single()
        val content = PhotoType.decode(got.content, 1)!!
        assertEquals(10 to 5, content.pixelWidth to content.pixelHeight)
        assertEquals(sha(Library.jpeg(10, 5)), content.assetId)
    }

    @Test fun aMissingPictureStopsTheExport() {
        val id = collection(listOf(photoOf("0".repeat(64))))
        assertEquals(PortableProblem.MISSING_FILE, assertFailsWith<PortableException> { here.share(id) }.problem)
    }
}
