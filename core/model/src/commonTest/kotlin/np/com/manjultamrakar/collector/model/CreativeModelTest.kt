package np.com.manjultamrakar.collector.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CreativeModelTest {
    private val registry = ElementRegistry(BuiltInTypes)
    private val contents = listOf(
        TextContent("Héllo\nthere", weight = 900, voice = TextVoice.WIDE, color = 0xFFE5484D),
        NoteContent("Milk"),
        ShapeContent(ShapeKind.HEART, filled = false),
        LineContent(bend = -.3f, dashed = true, startId = "a"),
        TapeContent(pattern = TapePattern.CHECKS),
        StrokeContent(listOf(-1.5f, 0f, 1.5f, 2.25f), PenKind.HIGHLIGHTER),
        LinkContent("https://example.org/a", "Example"),
        ScrapContent(ScrapKind.BOW, 0xFFE5484D),
    )

    @Test fun everyCreativeTypeSurvivesStorage() {
        for (content in contents) {
            val encoded = assertNotNull(encodeCreative(content))
            val element = CanvasElement("e", encoded.type.name, encoded.version, ElementTransform(0.0, 0.0, 1.0, 1.0), 0.0, encoded.json, createdAt = 0, modifiedAt = 0)
            val json = CollectorJson.encodeToString(CanvasElement.serializer(), element)
            assertEquals(content, registry.decode(CollectorJson.decodeFromString(CanvasElement.serializer(), json)))
        }
        assertEquals(CreativeTypes.size, contents.size)
    }

    @Test fun onlyNewShapesAndTapesNeedTheNewerVersion() {
        assertEquals(1, encodeCreative(ShapeContent(ShapeKind.GEM))?.version)
        assertEquals(2, encodeCreative(ShapeContent(ShapeKind.PILL))?.version)
        assertEquals(1, encodeCreative(TapeContent(pattern = TapePattern.CHECKS))?.version)
        assertEquals(2, encodeCreative(TapeContent(pattern = TapePattern.HEARTS))?.version)
    }

    @Test fun olderVersionsStillFindACoverTheyKnow() {
        val gem = DocumentAppearance().withCover(ShapeKind.GEM)
        assertEquals(CoverShape.GEM to null, gem.cover to gem.coverKind)
        val burst = gem.withCover(ShapeKind.BURST)
        assertEquals(CoverShape.GEM, burst.cover)
        assertEquals(ShapeKind.BURST, burst.shownCover)
        assertEquals(DocumentAppearance(), burst.withCover(ShapeKind.COOKIE))
    }

    @Test fun onlyWebAddressesBecomeLinks() {
        assertEquals("https://example.org/a?b=1", LinkContent.addressOf(" example.org/a?b=1 "))
        assertEquals("http://example.org", LinkContent.addressOf("http://example.org"))
        for (bad in listOf("", "hello", "javascript://example.org/x", "file:///etc/passwd", "intent://a.b", "a b.org", "https://", "x".repeat(3000) + ".org")) assertNull(LinkContent.addressOf(bad), bad)
        assertEquals("evil.example", LinkContent("https://bank.example@evil.example/login").host)
        assertEquals("example.org", LinkContent("https://www.example.org?q=/").host)
    }

    @Test fun photosAreNotCreative() = assertNull(encodeCreative(PhotoContent("a", 1, 1)))

    @Test fun aBentLineNeedsATallerBox() {
        val straight = LineContent()
        assertTrue(straight.copy(bend = .4f).heightFor(200.0) > straight.heightFor(200.0))
        assertEquals(straight.copy(bend = .4f).heightFor(200.0), straight.copy(bend = -.4f).heightFor(200.0))
    }

    @Test fun groupingCanBeUndone() {
        val change = GroupsChanged(listOf(GroupChange("a", null, "g"), GroupChange("b", "old", "g")))
        assertEquals(change, change.inverse().inverse())
        assertEquals(listOf(null, "old"), change.inverse().changes.map { it.after })
    }
}
