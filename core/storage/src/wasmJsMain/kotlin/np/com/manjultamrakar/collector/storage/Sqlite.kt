@file:OptIn(ExperimentalWasmJsInterop::class)

package np.com.manjultamrakar.collector.storage

import app.cash.sqldelight.Query
import app.cash.sqldelight.Transacter
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import kotlin.js.Promise
import np.com.manjultamrakar.collector.web.toJs
import np.com.manjultamrakar.collector.web.toKotlin
import org.khronos.webgl.Uint8Array

@JsModule("@sqlite.org/sqlite-wasm")
private external object SqliteModule {
    @JsName("default")
    fun start(): Promise<SqliteEngine>
}

internal external interface SqliteEngine : JsAny

internal external interface Sqlite : JsAny {
    fun changes(total: Boolean): Int
    fun close()
}

private external interface Statement : JsAny {
    fun step(): Boolean
    fun finalize()
}

internal fun startSqlite(): Promise<SqliteEngine> = SqliteModule.start()

private fun open(engine: SqliteEngine, content: Uint8Array?): Sqlite = js(
    """{
        const db = new engine.oo1.DB(":memory:");
        if (content) {
            const at = engine.wasm.allocFromTypedArray(content);
            const flags = engine.capi.SQLITE_DESERIALIZE_FREEONCLOSE | engine.capi.SQLITE_DESERIALIZE_RESIZEABLE;
            db.checkRc(engine.capi.sqlite3_deserialize(db.pointer, "main", at, content.length, content.length, flags));
        }
        return db;
    }""",
)

private fun copyOf(engine: SqliteEngine, db: Sqlite): Uint8Array = js("engine.capi.sqlite3_js_db_export(db)")

private fun prepare(db: Sqlite, sql: String): Statement = js("db.prepare(sql)")
private fun bindNothing(to: Statement, at: Int): Unit = js("{ to.bind(at, null); }")
private fun bindLong(to: Statement, at: Int, value: Long): Unit = js("{ to.bind(at, value); }")
private fun bindDouble(to: Statement, at: Int, value: Double): Unit = js("{ to.bind(at, value); }")
private fun bindText(to: Statement, at: Int, value: String): Unit = js("{ to.bind(at, value); }")
private fun bindBytes(to: Statement, at: Int, value: Uint8Array): Unit = js("{ to.bind(at, value); }")
private fun reset(statement: Statement): Unit = js("{ statement.reset(true); }")
private fun isNothing(from: Statement, at: Int): Boolean = js("from.get(at) === null")
private fun long(from: Statement, at: Int): Long = js("BigInt(from.get(at))")
private fun double(from: Statement, at: Int): Double = js("Number(from.get(at))")
private fun text(from: Statement, at: Int): String = js("String(from.get(at))")
private fun bytes(from: Statement, at: Int): Uint8Array = js("from.getBlob(at)")

internal class SqliteDriver(private val engine: SqliteEngine, content: Uint8Array?, private val onChange: () -> Unit) : SqlDriver {
    private val db = open(engine, content)
    private val ready = HashMap<Int, Statement>()
    private val listeners = HashMap<String, MutableSet<Query.Listener>>()
    private var transaction: Work? = null

    fun content(): Uint8Array = copyOf(engine, db)

    private fun <T> use(identifier: Int?, sql: String, binders: (SqlPreparedStatement.() -> Unit)?, block: (Statement) -> T): T {
        val statement = identifier?.let(ready::remove) ?: prepare(db, sql)
        try {
            binders?.invoke(Binder(statement))
            return block(statement)
        } finally {
            reset(statement)
            if (identifier == null || identifier in ready) statement.finalize() else ready[identifier] = statement
        }
    }

    override fun <R> executeQuery(
        identifier: Int?, sql: String, mapper: (SqlCursor) -> QueryResult<R>, parameters: Int, binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<R> = QueryResult.Value(use(identifier, sql, binders) { mapper(Rows(it)).value })

    override fun execute(identifier: Int?, sql: String, parameters: Int, binders: (SqlPreparedStatement.() -> Unit)?): QueryResult<Long> {
        val changed = use(identifier, sql, binders) { it.step(); db.changes(false).toLong() }
        if (transaction == null) onChange()
        return QueryResult.Value(changed)
    }

    override fun newTransaction(): QueryResult<Transacter.Transaction> {
        val outer = transaction
        if (outer == null) execute(null, "BEGIN IMMEDIATE", 0, null)
        return QueryResult.Value(Work(outer).also { transaction = it })
    }

    override fun currentTransaction(): Transacter.Transaction? = transaction

    override fun addListener(vararg queryKeys: String, listener: Query.Listener) {
        for (key in queryKeys) listeners.getOrPut(key) { LinkedHashSet() } += listener
    }

    override fun removeListener(vararg queryKeys: String, listener: Query.Listener) {
        for (key in queryKeys) listeners[key]?.remove(listener)
    }

    override fun notifyListeners(vararg queryKeys: String) =
        queryKeys.flatMapTo(LinkedHashSet()) { listeners[it].orEmpty() }.forEach(Query.Listener::queryResultsChanged)

    override fun close() {
        ready.values.forEach { it.finalize() }
        ready.clear()
        db.close()
    }

    private inner class Work(override val enclosingTransaction: Work?) : Transacter.Transaction() {
        override fun endTransaction(successful: Boolean): QueryResult<Unit> {
            if (enclosingTransaction == null) {
                execute(null, if (successful) "COMMIT" else "ROLLBACK", 0, null)
                transaction = null
                if (successful) onChange()
            } else {
                transaction = enclosingTransaction
            }
            return QueryResult.Unit
        }
    }

    private class Binder(private val to: Statement) : SqlPreparedStatement {
        override fun bindBytes(index: Int, bytes: ByteArray?) = if (bytes == null) bindNothing(to, index + 1) else bindBytes(to, index + 1, bytes.toJs())
        override fun bindLong(index: Int, long: Long?) = if (long == null) bindNothing(to, index + 1) else bindLong(to, index + 1, long)
        override fun bindDouble(index: Int, double: Double?) = if (double == null) bindNothing(to, index + 1) else bindDouble(to, index + 1, double)
        override fun bindString(index: Int, string: String?) = if (string == null) bindNothing(to, index + 1) else bindText(to, index + 1, string)
        override fun bindBoolean(index: Int, boolean: Boolean?) = bindLong(index, boolean?.let { if (it) 1L else 0L })
    }

    private class Rows(private val from: Statement) : SqlCursor {
        override fun next() = QueryResult.Value(from.step())
        override fun getString(index: Int) = if (isNothing(from, index)) null else text(from, index)
        override fun getLong(index: Int) = if (isNothing(from, index)) null else long(from, index)
        override fun getBytes(index: Int) = if (isNothing(from, index)) null else bytes(from, index).toKotlin()
        override fun getDouble(index: Int) = if (isNothing(from, index)) null else double(from, index)
        override fun getBoolean(index: Int) = getLong(index)?.let { it == 1L }
    }
}
