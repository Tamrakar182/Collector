@file:OptIn(ExperimentalWasmJsInterop::class)

package np.com.manjultamrakar.collector.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import kotlin.js.Promise
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.await
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import org.khronos.webgl.Uint8Array
import org.w3c.files.Blob

private external interface Vault : JsAny
private external interface Content : JsAny
private external interface Changes : JsAny

private fun openVault(): Promise<Vault> = js(
    """new Promise((done, failed) => {
        const request = indexedDB.open("collector", 1);
        request.onupgradeneeded = () => request.result.createObjectStore("kept");
        request.onsuccess = () => done(request.result);
        request.onerror = () => failed(request.error);
    })""",
)

private fun readAll(vault: Vault): Promise<Content> = js(
    """new Promise((done, failed) => {
        const transaction = vault.transaction("kept");
        const store = transaction.objectStore("kept");
        const keys = store.getAllKeys(), values = store.getAll();
        transaction.oncomplete = () => done({ keys: keys.result, values: values.result });
        transaction.onerror = transaction.onabort = () => failed(transaction.error);
    })""",
)

private fun countOf(content: Content): Int = js("content.keys.length")
private fun keyAt(content: Content, at: Int): String = js("content.keys[at]")
private fun blobAt(content: Content, at: Int): Blob = js("content.values[at]")

private fun joined(content: Content, prefix: String): Uint8Array? = js(
    """{
        const sizeAt = content.keys.indexOf(prefix + "size");
        if (sizeAt < 0) return null;
        const all = new Uint8Array(content.values[sizeAt]);
        content.keys.forEach((key, i) => {
            if (!key.startsWith(prefix + "block/")) return;
            const at = Number(key.slice(prefix.length + 6)) * $BLOCK;
            if (at < all.length) all.set(content.values[i].subarray(0, all.length - at), at);
        });
        return all;
    }""",
)

private fun newChanges(): Changes = js("new Map()")
private fun put(changes: Changes, key: String, value: Blob?): Unit = js("{ changes.set(key, value); }")

private fun compare(changes: Changes, prefix: String, before: Uint8Array?, after: Uint8Array): Unit = js(
    """{
        const old = before ?? new Uint8Array(0);
        for (let at = 0; at < after.length; at += $BLOCK) {
            const end = Math.min(at + $BLOCK, after.length);
            let isSame = end <= old.length;
            for (let i = at; isSame && i < end; i++) isSame = old[i] === after[i];
            if (!isSame) changes.set(prefix + "block/" + at / $BLOCK, after.slice(at, end));
        }
        for (let n = Math.ceil(after.length / $BLOCK); n * $BLOCK < old.length; n++) changes.set(prefix + "block/" + n, null);
        if (old.length !== after.length) changes.set(prefix + "size", after.length);
    }""",
)

private fun save(vault: Vault, changes: Changes): Promise<JsAny?> = js(
    """new Promise((done, failed) => {
        const transaction = vault.transaction("kept", "readwrite");
        const store = transaction.objectStore("kept");
        for (const [key, value] of changes) if (value === null) store.delete(key); else store.put(value, key);
        transaction.oncomplete = () => done(null);
        transaction.onabort = () => failed(transaction.error ?? new Error("aborted"));
    })""",
)

private const val BLOCK = 16384

enum class SavingProblem { FULL, FAILED }

class BrowserStorage private constructor(
    private val vault: Vault,
    private val engine: SqliteEngine,
    content: Content,
    private val scope: CoroutineScope,
    private val onSaving: (SavingProblem?) -> Unit,
) {
    private class Database(val driver: SqliteDriver, var saved: Uint8Array?, var isChanged: Boolean)

    private val databases = HashMap<String, Database>()
    private val found = HashMap<String, Uint8Array?>()
    private val changedFiles = LinkedHashMap<Path, Blob?>()
    private var saving: Job? = null
    private var isUrgent = false
    private val browserFiles = BrowserFiles { path, blob ->
        if (Kept.any { path.toString().startsWith("$ROOT/$it/") }) {
            changedFiles[path] = blob
            changed()
        }
    }

    val files: FileSystem get() = browserFiles
    val root: Path = ROOT.toPath()
    val isSaved get() = changedFiles.isEmpty() && databases.values.none { it.isChanged }

    init {
        for (name in listOf("collector.db", "analytics.db")) found[name] = joined(content, "$name/")
        for (i in 0 until countOf(content)) keyAt(content, i).let { if (it.startsWith(FILE)) browserFiles.restore(it.drop(FILE.length).toPath(), blobAt(content, i)) }
        browserFiles.createDirectories(root)
    }

    fun blob(path: Path): Blob = browserFiles.blob(path)

    internal fun database(name: String, schema: SqlSchema<QueryResult.Value<Unit>>): SqlDriver {
        val saved = found.remove(name)
        lateinit var database: Database
        val driver = SqliteDriver(engine, saved) { database.isChanged = true; changed() }
        database = Database(driver, saved, isChanged = saved == null)
        databases[name] = database
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        val version = driver.executeQuery(null, "PRAGMA user_version", { it.next(); QueryResult.Value(it.getLong(0) ?: 0L) }, 0).value
        if (version != schema.version) {
            if (version == 0L) schema.create(driver) else schema.migrate(driver, version, schema.version)
            driver.execute(null, "PRAGMA user_version = ${schema.version}", 0)
        }
        return driver
    }

    fun saveNow() {
        isUrgent = true
        changed()
    }

    private fun changed() {
        if (saving?.isActive == true && !isUrgent) return
        if (isWriting) return
        saving?.cancel()
        saving = scope.launch { saveAll() }
    }

    private var isWriting = false

    private suspend fun saveAll() {
        while (!isSaved) {
            if (!isUrgent) delay(GATHER_MS)
            isUrgent = false
            val changes = newChanges()
            val files = LinkedHashMap(changedFiles)
            for ((path, blob) in files) put(changes, FILE + path, blob)
            val copies = databases.filterValues { it.isChanged }.map { (name, database) ->
                database.isChanged = false
                val copy = database.driver.content()
                compare(changes, "$name/", database.saved, copy)
                database to copy
            }
            isWriting = true
            val problem = try {
                save(vault, changes).await<JsAny?>()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if ("quota" in e.toString().lowercase()) SavingProblem.FULL else SavingProblem.FAILED
            } finally {
                isWriting = false
            }
            if (problem == null) {
                for ((database, copy) in copies) database.saved = copy
                for ((path, blob) in files) if (changedFiles[path] === blob) changedFiles.remove(path)
            } else {
                for ((database, _) in copies) database.isChanged = true
            }
            onSaving(problem)
            if (problem != null) delay(AGAIN_MS)
        }
    }

    companion object {
        private const val ROOT = "/collector"
        private val Kept = listOf("assets/originals", "assets/thumbnails", "assets/derivatives", "previews")
        private const val FILE = "file:"
        private const val GATHER_MS = 150L
        private const val AGAIN_MS = 5_000L

        suspend fun open(scope: CoroutineScope, onSaving: (SavingProblem?) -> Unit): BrowserStorage {
            val engine = startSqlite()
            val vault = openVault().await<Vault>()
            val content = readAll(vault).await<Content>()
            return BrowserStorage(vault, engine.await(), content, scope, onSaving)
        }
    }
}
