package com.tamrakar.collector

import android.app.Application
import android.content.ComponentCallbacks2
import com.tamrakar.collector.app.AppGraph
import com.tamrakar.collector.app.androidServices
import com.tamrakar.collector.app.installAndroidDiagnostics
import com.tamrakar.collector.segmentation.MagicTouchSegmenter
import com.tamrakar.collector.segmentation.magicTouchNotice

class CollectorApplication : Application() {
    val graph by lazy { AppGraph(androidServices(this, { magicTouchNotice(this) }) { MagicTouchSegmenter(this, it) }) }

    override fun onCreate() {
        super.onCreate()
        graph.installAndroidDiagnostics(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) graph.state.onLowMemory()
    }
}
