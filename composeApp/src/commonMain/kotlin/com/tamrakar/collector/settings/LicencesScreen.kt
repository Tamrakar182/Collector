package com.tamrakar.collector.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.tamrakar.collector.analytics.error
import com.tamrakar.collector.app.AppState
import com.tamrakar.collector.app.LocalGraph
import com.tamrakar.collector.app.Screen
import com.tamrakar.collector.design.MorphIconButton
import com.tamrakar.collector.design.SectionLabel
import com.tamrakar.collector.model.CollectorJson
import com.tamrakar.collector.resources.Res
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Written by `./gradlew updateLicences`; see gradle/licences.gradle.kts. */
@Serializable
private class Notices(val libraries: List<Library>, val licences: Map<String, Licence>)

@Serializable
private class Library(val id: String, val name: String, val version: String = "", val by: String = "", val url: String = "", val licence: String) {
    /** Part of the app itself, rather than a library it was built with. */
    val bundled get() = id.startsWith("app:") || id.startsWith("bundled:")
}

@Serializable
private class Licence(val name: String, val text: String)

private class Reading(val title: String, val about: String, val url: String, val text: suspend () -> String)

@Composable
fun LicencesScreen() {
    val graph = LocalGraph.current
    val list = rememberLazyListState()
    var reading by remember { mutableStateOf<Reading?>(null) }
    val notices by produceState<Notices?>(null) {
        try {
            value = withContext(Dispatchers.Default) {
                CollectorJson.decodeFromString(Notices.serializer(), Res.readBytes("files/libraries.json").decodeToString())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            graph.analytics.error("licences.unreadable", e)
            graph.state.say("Couldn't open the licences")
        }
    }
    reading?.let { LicenceText(it) { reading = null }; return }
    Page("Licences", { graph.state.show(Screen.Settings) }) {
        val all = notices ?: return@Page
        val (bundled, libraries) = remember(all) { all.libraries.partition { it.bundled } }
        val open = { library: Library ->
            val licence = all.licences.getValue(library.licence)
            reading = Reading(library.name, listOf(library.version, library.by, licence.name).filter(String::isNotEmpty).joinToString(" · "), library.url) { licence.text }
        }
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(16.dp, 0.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            item { SectionLabel("Collector and what it includes", Modifier.padding(horizontal = 8.dp)) }
            items(bundled, key = { it.id }) { NoticeRow(it.name, it.by, all.licences.getValue(it.licence).name) { open(it) } }
            graph.services.engineNotice?.let { notice ->
                item {
                    NoticeRow("Inside MediaPipe", "Everything compiled into the engine that finds subjects", "Various") {
                        reading = Reading(
                            "Inside MediaPipe",
                            "MediaPipe's own notice, in full. It mentions sending metrics to Google; Collector has no network permission, so it cannot.",
                            "",
                        ) { notice() }
                    }
                }
            }
            item { SectionLabel("${libraries.size} open-source libraries", Modifier.padding(horizontal = 8.dp)) }
            items(libraries, key = { it.id }) { NoticeRow(it.name, "${it.id} ${it.version}", all.licences.getValue(it.licence).name) { open(it) } }
        }
    }
}

@Composable
private fun NoticeRow(name: String, detail: String, licence: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = colors.surfaceContainerHigh) {
        Row(Modifier.padding(14.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Text(licence.replace(" License", ""), style = MaterialTheme.typography.labelMedium, color = colors.primary)
        }
    }
}

@Composable
private fun LicenceText(reading: Reading, onBack: () -> Unit) {
    val graph = LocalGraph.current
    val links = LocalUriHandler.current
    var paragraphs by remember(reading) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(reading) {
        try {
            paragraphs = withContext(Dispatchers.Default) { reflow(reading.text()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            graph.analytics.error("licences.unreadable", e)
            graph.state.say("Couldn't open this licence")
        }
    }
    Page(reading.title, onBack, actions = {
        if (reading.url.isNotEmpty()) MorphIconButton(Icons.AutoMirrored.Rounded.OpenInNew, "Open website", { links.open(reading.url, graph.state) })
    }) {
        Text(reading.about, Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        // In pieces, because one of these texts is 3 MB long.
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp, 0.dp, 24.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (paragraphs == null) item { Text("Opening…") }
            items(paragraphs.orEmpty()) { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

internal fun androidx.compose.ui.platform.UriHandler.open(url: String, state: AppState) = try {
    openUri(url)
} catch (_: IllegalArgumentException) {
    state.say("Nothing here can open web pages")
}

/** Whether a line begins with a bullet, or with something like "2." or "(b)". Not a regex: there can be 59,000 lines. */
private fun startsItem(line: String): Boolean {
    val space = line.indexOf(' ')
    return space == 1 && line[0] in "*•-" || space in 2..5 && line[space - 1] in ".)" && (line[0] == '(' || space <= 4)
}

/** Licence files are wrapped for 80 columns; joins their lines again so that they fit any width. */
private fun reflow(text: String): List<String> {
    val paragraphs = mutableListOf<String>()
    val current = StringBuilder()
    var previous = 0
    fun finish() { if (current.isNotEmpty()) paragraphs += current.toString(); current.clear(); previous = 0 }
    for (raw in text.lineSequence()) {
        val line = raw.trim()
        // Rows of dashes only divide; they are as wide as the file was, not as the screen.
        if (line.isEmpty() || line.length > 4 && line.all { it in "-=*_#" }) { finish(); continue }
        if (current.isNotEmpty()) current.append(if (previous < 50 || startsItem(line)) '\n' else ' ')
        // A block without blank lines would otherwise be one enormous item.
        if (current.length > 4000) finish()
        current.append(line)
        previous = raw.trimEnd().length
    }
    finish()
    return paragraphs
}
