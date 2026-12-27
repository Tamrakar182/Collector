package np.com.manjultamrakar.collector

import android.app.Application
import android.content.ComponentCallbacks2
import np.com.manjultamrakar.collector.app.AppGraph
import np.com.manjultamrakar.collector.app.androidServices
import np.com.manjultamrakar.collector.app.installAndroidDiagnostics
import np.com.manjultamrakar.collector.segmentation.MagicTouchSegmenter
import np.com.manjultamrakar.collector.segmentation.magicTouchNotice

class CollectorApplication : Application() {
    val graph by lazy { AppGraph(androidServices(this, BuildConfig.SERVER, { magicTouchNotice(this) }) { MagicTouchSegmenter(this, it) }) }

    override fun onCreate() {
        super.onCreate()
        graph.installAndroidDiagnostics(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) graph.state.onLowMemory()
    }
}
