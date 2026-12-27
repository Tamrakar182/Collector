package np.com.manjultamrakar.collector.storage

import np.com.manjultamrakar.collector.storage.analyticsdb.AnalyticsDatabase
import np.com.manjultamrakar.collector.storage.db.CollectorDatabase

expect class DatabaseFactory {
    fun collector(): CollectorDatabase
    fun analytics(): AnalyticsDatabase
}
