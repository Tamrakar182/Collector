package np.com.manjultamrakar.collector.app

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import np.com.manjultamrakar.collector.analytics.AnalyticsEvent
import np.com.manjultamrakar.collector.analytics.AnalyticsRecorder
import np.com.manjultamrakar.collector.analytics.Level
import np.com.manjultamrakar.collector.analytics.error
import np.com.manjultamrakar.collector.analytics.safeStack
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.imaging.ImageCache
import np.com.manjultamrakar.collector.imaging.PhotoImporter
import np.com.manjultamrakar.collector.imaging.PieceExporter
import np.com.manjultamrakar.collector.imaging.StickerPictures
import np.com.manjultamrakar.collector.model.BuiltInTypes
import np.com.manjultamrakar.collector.model.ElementRegistry
import np.com.manjultamrakar.collector.rendering.CanvasRenderer
import np.com.manjultamrakar.collector.rendering.CoverRenderer
import np.com.manjultamrakar.collector.rendering.TextStage
import np.com.manjultamrakar.collector.rendering.builtInRenderers
import np.com.manjultamrakar.collector.settings.SettingsStore
import np.com.manjultamrakar.collector.storage.AssetStore
import np.com.manjultamrakar.collector.storage.DocumentStore
import np.com.manjultamrakar.collector.storage.LinkStore
import np.com.manjultamrakar.collector.storage.SqlAnalyticsStore
import np.com.manjultamrakar.collector.storage.newId

class AppGraph(val services: PlatformServices) {
    val storage = Dispatchers.IO.limitedParallelism(1)
    private val diagnostics = Dispatchers.IO.limitedParallelism(1)

    val events = SqlAnalyticsStore(services.databases.analytics())
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val analytics = AnalyticsRecorder(events, newId(), background, diagnostics)

    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> analytics.error("app.background_failure", e) },
    )

    val registry = ElementRegistry(BuiltInTypes)
    private val database = services.databases.collector()
    val documents = DocumentStore(database, registry, analytics)
    val assets = AssetStore(database, services.files, services.root / "assets", analytics)
    val links = LinkStore(database)
    val settings = SettingsStore(documents, scope, storage)
    val pictures = StickerPictures(assets, services, analytics)
    val images = ImageCache(assets, services, analytics, scope, pictures)
    val importer = PhotoImporter(assets, services, analytics)
    val exporter = PieceExporter(assets, pictures, services, analytics)
    val text = TextStage()
    val renderer = CanvasRenderer(registry, builtInRenderers(text))
    val covers = CoverRenderer(this)
    val state = AppState(this)

    val segmenter by lazy { services.segmenter?.invoke(analytics) }

    init {
        analytics.enabled = settings.value.diagnostics
        analytics.track("app.started") { "debug" to services.debug }
        scope.launch { delay(CLEANUP_DELAY_MS); withContext(storage) { assets.collectOrphans() } }
    }

    fun recordCrash(error: Throwable) =
        analytics.recordNow(AnalyticsEvent("app.crash", Level.ERROR, stack = error.safeStack()))

    private companion object {
        const val CLEANUP_DELAY_MS = 15_000L
    }
}
