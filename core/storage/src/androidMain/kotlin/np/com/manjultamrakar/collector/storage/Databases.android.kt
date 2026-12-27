package np.com.manjultamrakar.collector.storage

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlSchema
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import np.com.manjultamrakar.collector.storage.analyticsdb.AnalyticsDatabase
import np.com.manjultamrakar.collector.storage.db.CollectorDatabase

actual class DatabaseFactory(private val context: Context) {
    actual fun collector() = CollectorDatabase(driver(CollectorDatabase.Schema, "collector.db"))
    actual fun analytics() = AnalyticsDatabase(driver(AnalyticsDatabase.Schema, "analytics.db"))

    private fun driver(schema: SqlSchema<QueryResult.Value<Unit>>, name: String) = AndroidSqliteDriver(
        schema, context, name,
        callback = object : AndroidSqliteDriver.Callback(schema) {
            override fun onConfigure(db: SupportSQLiteDatabase) {
                super.onConfigure(db)
                db.setForeignKeyConstraintsEnabled(true)
                db.enableWriteAheadLogging()
            }
        },
    )
}
