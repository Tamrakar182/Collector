package np.com.manjultamrakar.collector.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import np.com.manjultamrakar.collector.app.IO
import np.com.manjultamrakar.collector.analytics.Level
import np.com.manjultamrakar.collector.analytics.StoredEvent
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.app.LocalGraph
import np.com.manjultamrakar.collector.app.PlatformBackHandler
import np.com.manjultamrakar.collector.app.Screen
import np.com.manjultamrakar.collector.app.wallpaperScheme
import np.com.manjultamrakar.collector.design.Choice
import np.com.manjultamrakar.collector.design.MorphIconButton
import np.com.manjultamrakar.collector.design.SectionLabel
import np.com.manjultamrakar.collector.design.ThemePicker
import okio.buffer
import okio.use
import kotlin.time.Clock

@Composable
internal fun Page(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    PlatformBackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MorphIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
            Spacer(Modifier.weight(1f))
            actions()
        }
        Text(title, Modifier.padding(start = 24.dp, bottom = 8.dp), style = MaterialTheme.typography.displaySmall)
        content()
    }
}

private const val REPOSITORY = "https://github.com/Tamrakar182/Collector"

@Composable
fun SettingsScreen() {
    val graph = LocalGraph.current
    val settings = graph.settings.value
    val update = graph.settings::update
    val stored by produceState<Long?>(null) { value = withContext(graph.storage) { graph.assets.storedBytes() } }
    Page("Settings", { graph.state.show(Screen.Library) }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            SectionLabel("Brightness")
            Choice(Brightness.entries, settings.brightness, { if (it == Brightness.AMOLED) "AMOLED" else it.name.lowercase().replaceFirstChar(Char::uppercase) }, { b -> update { it.copy(brightness = b) } })
            SectionLabel("Colour")
            ThemePicker(settings.theme, { t -> update { it.copy(theme = t) } })
            Group(Modifier.padding(top = 24.dp)) {
                if (wallpaperScheme(false) != null) {
                    Toggle("Match my wallpaper", "Collections keep their own colours", settings.theme == AppSettings.WALLPAPER) { on ->
                        update { it.copy(theme = if (on) AppSettings.WALLPAPER else "tangerine") }
                    }
                }
                Toggle("Snap to line up", "Pieces click into place beside each other", settings.snapping) { on -> update { it.copy(snapping = on) } }
                Toggle("Show performance", "Live numbers over the canvas", settings.inspector) { on -> update { it.copy(inspector = on) } }
            }
            SectionLabel("Diagnostics")
            Group {
                Toggle("Keep a diagnostic log", "Timings, actions and errors, stored only on this device. Never names, text or photos.", settings.diagnostics) { on ->
                    if (!on) graph.analytics.track("diagnostics.enabled") { "on" to false }
                    graph.analytics.enabled = on
                    if (on) graph.analytics.track("diagnostics.enabled") { "on" to true }
                    update { it.copy(diagnostics = on) }
                }
                Tile({ graph.state.show(Screen.Diagnostics) }) {
                    Text("View the log", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                }
            }
            if (graph.state.sharing.canLink) {
                SectionLabel("Sharing")
                Group {
                    Tile({ graph.state.show(Screen.Links) }) {
                        Text("Shared links", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                    }
                }
            }
            SectionLabel("Storage")
            Group {
                Tile {
                    Text("Original photos", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(stored?.let(::size) ?: "…", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
            Text(
                "Photos you delete from a canvas stay in its history, so undo and replay keep working. They go when the collection is deleted forever.",
                Modifier.padding(4.dp, 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SectionLabel("About")
            Group {
                val links = LocalUriHandler.current
                Tile {
                    Text("Version", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(graph.services.version, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                Tile({ graph.state.show(Screen.Licences) }) {
                    Text("Open-source licences", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                }
                for ((label, page) in listOf("Source code" to "", "Privacy policy" to "/blob/main/PRIVACY.md")) {
                    Tile({ links.open(REPOSITORY + page, graph.state) }) {
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null)
                    }
                }
            }
        }
    }
}

@Composable
private fun Group(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Column(modifier.clip(RoundedCornerShape(24.dp)), Arrangement.spacedBy(2.dp)) { content() }

@Composable
private fun Tile(onClick: (() -> Unit)? = null, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(20.dp, 16.dp),
        verticalAlignment = Alignment.CenterVertically, content = content,
    )

@Composable
private fun Toggle(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .toggleable(on, role = Role.Switch, onValueChange = onChange).padding(20.dp, 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, null)
    }

private enum class Filter(val label: String, val level: Level) { ALL("Everything", Level.DEBUG), INFO("Actions", Level.INFO), WARN("Problems", Level.WARN) }

@Composable
fun DiagnosticsScreen() {
    val graph = LocalGraph.current
    var filter by remember { mutableStateOf(Filter.ALL) }
    var version by remember { mutableIntStateOf(0) }
    var total by remember { mutableStateOf(0L) }
    var events by remember { mutableStateOf<List<StoredEvent>?>(null) }
    LaunchedEffect(filter, version) {
        graph.analytics.flush()
        withContext(Dispatchers.IO) { graph.events.recent(filter.level, 500) to graph.events.count() }.let { events = it.first; total = it.second }
    }
    val share = graph.services.shareFile
    Page("Diagnostics", { graph.state.show(Screen.Settings) }, actions = {
        if (share != null) {
            MorphIconButton(Icons.Rounded.IosShare, "Export", {
                graph.scope.launch {
                    graph.analytics.flush()
                    val folder = graph.services.root / "exports"
                    val file = folder / "collector-diagnostics.jsonl"
                    withContext(Dispatchers.IO) {
                        graph.services.files.createDirectories(folder)
                        graph.services.files.sink(file).buffer().use(graph.events::export)
                    }
                    share(file, "application/x-ndjson")
                }
            }, enabled = total > 0)
        }
        MorphIconButton(Icons.Rounded.DeleteSweep, "Clear log", { graph.scope.launch { withContext(Dispatchers.IO) { graph.events.clear() }; version++ } }, enabled = total > 0)
    }) {
        Text("$total events, only on this device", Modifier.padding(start = 24.dp, bottom = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Choice(Filter.entries, filter, { it.label }, { filter = it }, Modifier.padding(horizontal = 24.dp))
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (events?.isEmpty() == true) item { Text(if (filter == Filter.WARN) "No problems recorded." else "Nothing recorded.", Modifier.padding(8.dp)) }
            items(events.orEmpty(), key = { it.sequence }) { EventRow(it) }
        }
    }
}

@Composable
private fun EventRow(stored: StoredEvent) {
    val e = stored.event
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Surface({ open = !open }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = colors.surfaceContainerHigh) {
        Column(Modifier.padding(14.dp, 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dot = when (e.level) { Level.ERROR -> colors.error; Level.WARN -> colors.tertiary; Level.INFO -> colors.primary; Level.DEBUG -> colors.outlineVariant }
                Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(12.dp))
                Text(e.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                e.durationMs?.let { Text("${(it * 10).toLong() / 10.0} ms", style = MaterialTheme.typography.labelMedium) }
                Spacer(Modifier.width(12.dp))
                Text(age(stored.timestamp), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            if (e.attributes.isNotEmpty()) {
                Text(e.attributes.entries.joinToString("  ") { "${it.key}=${it.value}" }, Modifier.padding(start = 22.dp, top = 2.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = if (open) 20 else 1)
            }
            if (open) {
                val more = listOfNotNull(e.documentId?.let { "document $it" }, e.operationId?.let { "operation $it" }, "session ${stored.sessionId}", e.stack)
                Text(more.joinToString("\n"), Modifier.padding(start = 22.dp, top = 6.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            }
        }
    }
}

private fun age(at: Long): String {
    val s = (Clock.System.now().toEpochMilliseconds() - at) / 1000
    return if (s < 60) "${s}s" else if (s < 3600) "${s / 60}m" else if (s < 86_400) "${s / 3600}h" else "${s / 86_400}d"
}

private fun size(bytes: Long) = when {
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 -> "${bytes * 10 / (1024 * 1024) / 10.0} MB"
    else -> "${bytes * 10 / (1024L * 1024 * 1024) / 10.0} GB"
}
