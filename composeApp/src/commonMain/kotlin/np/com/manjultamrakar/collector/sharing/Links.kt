package np.com.manjultamrakar.collector.sharing

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.alexzhirkevich.qrose.matrix.qr.QrEncoder
import kotlin.time.Clock
import np.com.manjultamrakar.collector.links.LinkService
import np.com.manjultamrakar.collector.app.LocalGraph
import np.com.manjultamrakar.collector.app.Screen
import np.com.manjultamrakar.collector.design.MorphIconButton
import np.com.manjultamrakar.collector.settings.Page
import np.com.manjultamrakar.collector.storage.SavedLink

@Composable
internal fun MadeLink(state: SharingState, link: SavedLink) = AlertDialog(
    onDismissRequest = state::hideMade,
    icon = { Icon(Icons.Rounded.Link, null) },
    title = { Text("Link to “${link.title}”") },
    text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            QrPicture(state.addressOf(link), Modifier.widthIn(max = 240.dp).fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            Text(
                if (link.edits) "Anyone with the whole link can change this canvas. It opens in the Collector app or a browser. ${remaining(link)}."
                else "Send the whole link, only to people who should see this. ${remaining(link)}. You can turn it off in Settings, under Shared links.",
            )
        }
    },
    confirmButton = { Button({ state.send(link) }) { Text("Send") } },
    dismissButton = {
        TextButton({ state.copy(link) }) { Text("Copy") }
        TextButton(state::hideMade) { Text("Done") }
    },
)

@Composable
internal fun QrPicture(text: String, modifier: Modifier = Modifier) {
    val code = remember(text) { QrEncoder().encode(text) }
    Canvas(
        modifier.aspectRatio(1f).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(20.dp)
            .semantics { contentDescription = "QR code of the link" },
    ) {
        val side = size.width / code.width
        for (y in 0 until code.width) for (x in 0 until code.width) {
            if (code[x, y]) drawRect(Color.Black, Offset(x * side, y * side), Size(side + .5f, side + .5f))
        }
    }
}

@Composable
internal fun OpenLink(state: SharingState, link: String) {
    var text by remember(link) { mutableStateOf(link) }
    val copy = state.addressIn(text)
    val room = state.roomIn(text)
    val isLink = copy != null || room != null
    AlertDialog(
        onDismissRequest = state::stopOpening,
        modifier = Modifier.imePadding(),
        icon = { Icon(Icons.Rounded.Link, null) },
        title = { Text("Open a link") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(if (room == null) "Adds a collection to your library, or joins a canvas someone shares with you." else "You'll be working on the same canvas as everyone else with this link.")
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Link") }, maxLines = 4, shape = RoundedCornerShape(24.dp),
                    isError = text.isNotBlank() && !isLink,
                    supportingText = { if (text.isNotBlank() && !isLink) Text("Paste a whole Collector link, including the part after the #") },
                )
                if (room != null) NameField(state)
            }
        },
        confirmButton = { Button({ room?.let(state::join) ?: copy?.let(state::open) }, enabled = isLink) { Text(if (room == null) "Open" else "Join") } },
        dismissButton = { TextButton(state::stopOpening) { Text("Cancel") } },
    )
}

@Composable
fun LinksScreen(state: SharingState) {
    val graph = LocalGraph.current
    var ending by remember { mutableStateOf<SavedLink?>(null) }
    LaunchedEffect(Unit) { state.loadLinks() }
    Page("Shared links", { graph.state.show(Screen.Settings) }) {
        Text(
            if (state.links.isEmpty()) "Links you make to collections are listed here until they end." else "Links keep working after a collection is deleted, until they end or you turn them off.",
            Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp, 0.dp, 24.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.links, key = { it.id }) { link ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(20.dp, 8.dp, 8.dp, 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(link.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(if (link.edits) "Editing together. ${remaining(link)}" else remaining(link), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    MorphIconButton(Icons.Rounded.QrCode2, "Show the link to ${link.title}", { state.show(link) })
                    MorphIconButton(Icons.Rounded.ContentCopy, "Copy the link to ${link.title}", { state.copy(link) })
                    MorphIconButton(Icons.Rounded.LinkOff, "Turn off the link to ${link.title}", { ending = link })
                }
            }
        }
    }
    ending?.let { link ->
        AlertDialog(
            onDismissRequest = { ending = null },
            icon = { Icon(Icons.Rounded.LinkOff, null) },
            title = { Text("Turn off this link?") },
            text = { Text(if (link.edits) "Editing “${link.title}” together ends for everyone. Each person keeps a copy." else "The uploaded copy of “${link.title}” is deleted. Copies people already saved stay with them.") },
            confirmButton = { Button({ state.revoke(link); ending = null }) { Text("Turn off") } },
            dismissButton = { TextButton({ ending = null }) { Text("Keep") } },
        )
    }
}

private fun remaining(link: SavedLink): String {
    if (link.expiresAt == LinkService.WHILE_USED) return "Works until nobody opens it for ${LinkService.UNUSED_DAYS} days"
    val hours = (link.expiresAt - Clock.System.now().toEpochMilliseconds()) / 3_600_000
    return when {
        hours < 1 -> "Works for less than an hour"
        hours < 24 -> if (hours == 1L) "Works for 1 more hour" else "Works for $hours more hours"
        else -> ((hours + 12) / 24).let { if (it == 1L) "Works for 1 more day" else "Works for $it more days" }
    }
}
