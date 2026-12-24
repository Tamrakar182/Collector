package com.tamrakar.collector.storage

import com.tamrakar.collector.storage.analyticsdb.AnalyticsDatabase
import com.tamrakar.collector.storage.db.CollectorDatabase

/** Opens both databases with foreign keys enforced. */
expect class DatabaseFactory {
    fun collector(): CollectorDatabase
    fun analytics(): AnalyticsDatabase
}
