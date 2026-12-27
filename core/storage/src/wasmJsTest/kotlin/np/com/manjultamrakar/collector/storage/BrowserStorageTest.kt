package np.com.manjultamrakar.collector.storage

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import np.com.manjultamrakar.collector.model.AddSource
import np.com.manjultamrakar.collector.model.BuiltInTypes
import np.com.manjultamrakar.collector.model.CanvasElement
import np.com.manjultamrakar.collector.model.DocumentAppearance
import np.com.manjultamrakar.collector.model.ElementRegistry
import np.com.manjultamrakar.collector.model.ElementTransform
import np.com.manjultamrakar.collector.model.ElementsAdded
import np.com.manjultamrakar.collector.model.OperationReducer
import np.com.manjultamrakar.collector.model.PhotoContent
import np.com.manjultamrakar.collector.model.PhotoType
import okio.Buffer
import okio.FileNotFoundException
import okio.buffer
import okio.use

class BrowserStorageTest {
    private val registry = ElementRegistry(BuiltInTypes)

    private suspend fun visit(work: suspend (BrowserStorage) -> Unit) = withContext(Dispatchers.Default) {
        coroutineScope {
            val storage = BrowserStorage.open(this) { assertEquals(null, it) }
            work(storage)
            while (!storage.isSaved) delay(20)
        }
    }

    @Test fun everythingIsThereOnTheNextVisit() = runTest {
        val photo = ByteArray(300_000) { (it * 31).toByte() }
        lateinit var id: String
        lateinit var asset: Asset
        visit { storage ->
            val db = DatabaseFactory(storage).collector()
            val assets = AssetStore(db, storage.files, storage.root / "assets")
            asset = assets.import(Buffer().write(photo)) { ImageInfo(10, 20, "image/png") }!!
            val documents = DocumentStore(db, registry)
            id = documents.create("Trip", DocumentAppearance())
            val state = documents.open(id)!!.state
            val pieces = List(300) {
                CanvasElement("e$it", "photo", 1, ElementTransform(it.toDouble(), .1, 9.0, 9.0), 1.0 * it, PhotoType.encode(PhotoContent(asset.id, 10, 20)), createdAt = 1, modifiedAt = 1)
            }
            val added = documents.operation(state, ElementsAdded(pieces, AddSource.IMPORT))
            documents.append(added, OperationReducer.reduce(state, added))
        }
        visit { storage ->
            val db = DatabaseFactory(storage).collector()
            val opened = DocumentStore(db, registry).open(id)!!
            assertEquals(300, opened.state.elements.size)
            assertEquals("Trip", opened.state.title)
            assertContentEquals(photo, storage.files.read(AssetStore(db, storage.files, storage.root / "assets").original(asset.id)) { readByteArray() })
            storage.files.delete(storage.root / "assets" / "originals" / asset.id)
            DocumentStore(db, registry).rename(id, "Later")
        }
        visit { storage ->
            assertEquals("Later", DocumentStore(DatabaseFactory(storage).collector(), registry).open(id)!!.state.title)
            assertFailsWith<FileNotFoundException> { storage.files.read(storage.root / "assets" / "originals" / asset.id) { readByteArray() } }
        }
    }

    @Test fun filesCanBeWrittenInAnyOrder() = runTest {
        visit { storage ->
            val path = storage.root / "file"
            storage.files.openReadWrite(path).use { file ->
                file.sink(6).buffer().use { it.writeUtf8("world") }
                file.write(0, Buffer().writeUtf8("hello "), 6)
            }
            assertEquals("hello world", storage.files.read(path) { readUtf8() })
            storage.files.appendingSink(path).buffer().use { it.writeUtf8("!") }
            storage.files.copy(path, storage.root / "copy")
            assertEquals(12, storage.files.metadata(storage.root / "copy").size)
            assertEquals(listOf("copy", "file"), storage.files.list(storage.root).map { it.name }.filter { it != "assets" })
        }
    }
}
