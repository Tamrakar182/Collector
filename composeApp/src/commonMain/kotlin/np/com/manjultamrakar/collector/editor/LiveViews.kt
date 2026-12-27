package np.com.manjultamrakar.collector.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import np.com.manjultamrakar.collector.app.LocalGraph
import np.com.manjultamrakar.collector.canvas.Vec
import np.com.manjultamrakar.collector.canvas.corners
import np.com.manjultamrakar.collector.design.SectionLabel
import np.com.manjultamrakar.collector.links.RoomState
import np.com.manjultamrakar.collector.sharing.LiveCanvas
import np.com.manjultamrakar.collector.sharing.NameField
import np.com.manjultamrakar.collector.sharing.Person
import np.com.manjultamrakar.collector.sharing.QrPicture

private val PersonColors = listOf(0xFFB3261E, 0xFF1565C0, 0xFF2E7D32, 0xFF8E24AA, 0xFFAD5700, 0xFF00796B, 0xFFC2185B, 0xFF4527A0).map { Color(it) }

private val Person.color get() = PersonColors[number.mod(PersonColors.size)]

private val Person.initial get() = name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"

@Composable
fun PeopleOverlay(editor: EditorState, live: LiveCanvas, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium.copy(color = Color.White)
    Canvas(modifier.fillMaxSize()) {
        val camera = editor.camera
        if (!camera.hasViewport || camera.zoom == 0.0) return@Canvas
        editor.sessionTick
        for (person in live.people) {
            val frames = person.selection.mapNotNull { editor.document.elements[it] }.filter { it.visible }.map { editor.transformOf(it).corners().map(camera::toScreen) }
            for (frame in frames) {
                val path = Path()
                frame.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x.toFloat(), p.y.toFloat()) else path.lineTo(p.x.toFloat(), p.y.toFloat()) }
                path.close()
                drawPath(path, person.color, style = Stroke(2.dp.toPx()))
            }
            val at: Vec = person.at?.let(camera::toScreen) ?: frames.flatten().minByOrNull { it.y } ?: continue
            val tip = Offset(at.x.toFloat(), at.y.toFloat())
            if (person.at != null) drawCircle(person.color, 6.dp.toPx(), tip)
            val label = measurer.measure(person.name, style, maxLines = 1)
            val pad = 8.dp.toPx()
            val corner = tip + Offset(8.dp.toPx(), 8.dp.toPx())
            drawRoundRect(person.color, corner, Size(label.size.width + pad * 2, label.size.height + pad), CornerRadius(12.dp.toPx()))
            drawText(label, topLeft = corner + Offset(pad, pad / 2))
        }
    }
}

@Composable
fun LiveBadge(live: LiveCanvas, onClick: () -> Unit) {
    val people = live.people
    val summary = if (people.isEmpty()) "Shared canvas. Nobody else is here" else "Shared canvas. Here now: ${people.joinToString { it.name }}"
    Surface(onClick, Modifier.semantics { contentDescription = summary }, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 2.dp) {
        Row(Modifier.height(48.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            for (person in people.take(SHOWN)) Portrait(person)
            if (people.size > SHOWN) Text("+${people.size - SHOWN}", style = MaterialTheme.typography.labelLarge)
            Icon(
                when (live.state) {
                    RoomState.LIVE -> Icons.Rounded.CloudDone
                    RoomState.CONNECTING, RoomState.CATCHING_UP -> Icons.Rounded.CloudSync
                    RoomState.OFFLINE, RoomState.FULL, RoomState.ENDED -> Icons.Rounded.CloudOff
                },
                null, tint = if (live.state == RoomState.FULL || live.state == RoomState.ENDED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val SHOWN = 2

@Composable
private fun Portrait(person: Person) = Box(
    Modifier.size(28.dp).background(person.color, CircleShape).border(1.dp, MaterialTheme.colorScheme.surface, CircleShape), contentAlignment = Alignment.Center,
) { Text(person.initial, color = Color.White, style = MaterialTheme.typography.labelLarge) }

@Composable
fun LiveSheet(editor: EditorState, live: LiveCanvas, onDismiss: () -> Unit) {
    val sharing = LocalGraph.current.state.sharing
    LaunchedEffect(Unit) { sharing.loadLinks() }
    val own = sharing.ownLink(live.membership)
    val address = sharing.addressOf(live.membership)
    var ending by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text("Editing together", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(explain(live), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (live.state == RoomState.OFFLINE) TextButton(live::resume) { Text("Try now") }
            if (live.state != RoomState.ENDED) {
                SectionLabel("Here now")
                if (live.people.isEmpty()) Text("Only you")
                for (person in live.people) {
                    Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Portrait(person)
                        Text(person.name, style = MaterialTheme.typography.titleMedium)
                    }
                }
                Spacer(Modifier.height(16.dp))
                NameField(sharing)
                SectionLabel("Invite people")
                Text("Anyone with this link can change the canvas.")
                Spacer(Modifier.height(12.dp))
                QrPicture(address, Modifier.align(Alignment.CenterHorizontally).widthIn(max = 200.dp).fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ sharing.send(address) }) { Text("Send") }
                    OutlinedButton({ sharing.copy(address) }) { Text("Copy") }
                }
            }
            Spacer(Modifier.height(24.dp))
            OutlinedButton({ if (live.state == RoomState.ENDED) { onDismiss(); sharing.leave(editor.document.id, null) } else ending = true }) {
                Text(if (live.state == RoomState.ENDED) "Keep as my own" else if (own != null) "Stop sharing" else "Leave")
            }
        }
    }
    if (ending) AlertDialog(
        onDismissRequest = { ending = false },
        title = { Text(if (own != null) "Stop sharing with everyone?" else "Leave this canvas?") },
        text = {
            val lost = if (live.unsent) " Changes the others haven't received yet stay only with you." else ""
            Text((if (own != null) "The link stops working. Everyone keeps a copy of their own." else "You keep a copy of your own. Later changes aren't shared.") + lost)
        },
        confirmButton = { Button({ ending = false; onDismiss(); sharing.leave(editor.document.id, own) }) { Text(if (own != null) "Stop sharing" else "Leave") } },
        dismissButton = { TextButton({ ending = false }) { Text("Cancel") } },
    )
}

private fun explain(live: LiveCanvas) = when (live.state) {
    RoomState.LIVE -> if (live.unsent) "Sending your changes" else "Everyone has your latest changes"
    RoomState.CONNECTING, RoomState.CATCHING_UP -> "Connecting"
    RoomState.OFFLINE -> "Not connected. You can keep working, and your changes are sent when you're back."
    RoomState.FULL -> "This shared canvas is full. New changes stay on this device."
    RoomState.ENDED -> "Sharing has ended. Your copy is still here, and you can keep it as your own."
}
