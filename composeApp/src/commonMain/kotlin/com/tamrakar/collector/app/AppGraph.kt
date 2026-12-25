package com.tamrakar.collector.app

import com.tamrakar.collector.analytics.AnalyticsEvent
import com.tamrakar.collector.analytics.AnalyticsRecorder
import com.tamrakar.collector.analytics.Level
import com.tamrakar.collector.analytics.error
import com.tamrakar.collector.analytics.safeStack
import com.tamrakar.collector.analytics.track
import com.tamrakar.collector.imaging.ImageCache
import com.tamrakar.collector.imaging.PhotoImporter
import com.tamrakar.collector.imaging.PieceExporter
import com.tamrakar.collector.imaging.StickerPictures
import com.tamrakar.collector.model.BuiltInTypes
import com.tamrakar.collector.model.ElementRegistry
import com.tamrakar.collector.rendering.CanvasRenderer
import com.tamrakar.collector.rendering.CoverRenderer
import com.tamrakar.collector.rendering.builtInRenderers
import com.tamrakar.collector.settings.SettingsStore
import com.tamrakar.collector.storage.AssetStore
import com.tamrakar.collector.storage.DocumentStore
import com.tamrakar.collector.storage.SqlAnalyticsStore
import com.tamrakar.collector.storage.newId
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Hand-wired dependencies, created once per process. */
class AppGraph(val services: PlatformServices) {
    /** One thread at a time, in order: this is what keeps an operation log a log. */
    val storage = Dispatchers.IO.limitedParallelism(1)
    private val diagnostics = Dispatchers.IO.limitedParallelism(1)

    val events = SqlAnalyticsStore(services.databases.analytics())
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val analytics = AnalyticsRecorder(events, newId(), background, diagnostics)

    /** Outlives screens, so saving finishes even if the user leaves straight away. */
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> analytics.error("app.background_failure", e) },
    )

    val registry = ElementRegistry(BuiltInTypes)
    private val database = services.databases.collector()
    val documents = DocumentStore(database, registry, analytics)
    val assets = AssetStore(database, services.files, services.root / "assets", analytics)
    val settings = SettingsStore(documents, scope, storage)
    val pictures = StickerPictures(assets, services, analytics)
    val images = ImageCache(assets, services, analytics, scope, pictures)
    val importer = PhotoImporter(assets, services, analytics)
    val exporter = PieceExporter(assets, pictures, services, analytics)
    val renderer = CanvasRenderer(registry, builtInRenderers())
    val covers = CoverRenderer(this)
    val state = AppState(this)

    /** Loads nothing until it is first asked for something. */
    val segmenter by lazy { services.segmenter?.invoke(analytics) }

    init {
        analytics.enabled = settings.value.diagnostics
        analytics.track("app.started") { "debug" to services.debug }
        // Housekeeping, well clear of startup: storage has one lane and the library needs it first.
        scope.launch { delay(CLEANUP_DELAY_MS); withContext(storage) { assets.collectOrphans() } }
    }

    fun recordCrash(error: Throwable) =
        analytics.recordNow(AnalyticsEvent("app.crash", Level.ERROR, stack = error.safeStack()))

    private companion object {
        const val CLEANUP_DELAY_MS = 15_000L
    }
}
