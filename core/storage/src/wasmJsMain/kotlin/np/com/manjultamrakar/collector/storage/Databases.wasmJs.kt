package np.com.manjultamrakar.collector.storage

import np.com.manjultamrakar.collector.storage.analyticsdb.AnalyticsDatabase
import np.com.manjultamrakar.collector.storage.db.CollectorDatabase

actual class DatabaseFactory(private val storage: BrowserStorage) {
    actual fun collector() = CollectorDatabase(storage.database("collector.db", CollectorDatabase.Schema))
    actual fun analytics() = AnalyticsDatabase(storage.database("analytics.db", AnalyticsDatabase.Schema))
}
