package com.tamrakar.collector.storage

import com.tamrakar.collector.storage.analyticsdb.AnalyticsDatabase
import com.tamrakar.collector.storage.db.CollectorDatabase

expect class DatabaseFactory {
    fun collector(): CollectorDatabase
    fun analytics(): AnalyticsDatabase
}
