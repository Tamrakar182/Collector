package com.tamrakar.collector.storage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.tamrakar.collector.storage.analyticsdb.AnalyticsDatabase
import com.tamrakar.collector.storage.db.CollectorDatabase
import java.util.Properties

/** [directory] null keeps everything in memory. */
actual class DatabaseFactory(private val directory: String? = null) {
    private fun driver(name: String) = JdbcSqliteDriver(
        if (directory == null) JdbcSqliteDriver.IN_MEMORY else "jdbc:sqlite:$directory/$name",
        Properties().apply { put("foreign_keys", "true") },
    )

    actual fun collector(): CollectorDatabase {
        val driver = driver("collector.db")
        CollectorDatabase.Schema.createIfNeeded(driver)
        return CollectorDatabase(driver)
    }

    actual fun analytics(): AnalyticsDatabase {
        val driver = driver("analytics.db")
        AnalyticsDatabase.Schema.createIfNeeded(driver)
        return AnalyticsDatabase(driver)
    }

    private fun app.cash.sqldelight.db.SqlSchema<app.cash.sqldelight.db.QueryResult.Value<Unit>>.createIfNeeded(driver: JdbcSqliteDriver) {
        val version = driver.executeQuery(null, "PRAGMA user_version", { c ->
            c.next()
            app.cash.sqldelight.db.QueryResult.Value(c.getLong(0) ?: 0L)
        }, 0).value
        if (version == 0L) {
            create(driver)
            driver.execute(null, "PRAGMA user_version = ${this.version}", 0)
        }
    }
}
