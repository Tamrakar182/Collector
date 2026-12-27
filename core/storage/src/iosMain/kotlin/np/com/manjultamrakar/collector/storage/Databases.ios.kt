package np.com.manjultamrakar.collector.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlSchema
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import co.touchlab.sqliter.DatabaseConfiguration
import np.com.manjultamrakar.collector.storage.analyticsdb.AnalyticsDatabase
import np.com.manjultamrakar.collector.storage.db.CollectorDatabase

actual class DatabaseFactory {
    actual fun collector() = CollectorDatabase(driver(CollectorDatabase.Schema, "collector.db"))
    actual fun analytics() = AnalyticsDatabase(driver(AnalyticsDatabase.Schema, "analytics.db"))

    private fun driver(schema: SqlSchema<QueryResult.Value<Unit>>, name: String) = NativeSqliteDriver(
        schema, name,
        onConfiguration = {
            it.copy(extendedConfig = DatabaseConfiguration.Extended(foreignKeyConstraints = true))
        },
    )
}
