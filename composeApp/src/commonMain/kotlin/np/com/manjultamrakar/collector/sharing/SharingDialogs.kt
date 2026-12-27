package np.com.manjultamrakar.collector.sharing

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import np.com.manjultamrakar.collector.links.LinkService
import np.com.manjultamrakar.collector.design.Choice
import np.com.manjultamrakar.collector.design.SectionLabel

@Composable
fun SharingDialogs(state: SharingState) {
    state.offer?.let { Offer(state, it) }
    state.work?.let { Working(state, it) }
    state.made?.let { MadeLink(state, it) }
    state.opening?.let { OpenLink(state, it) }
}

@Composable
private fun Offer(state: SharingState, offer: ShareOffer) = AlertDialog(
    onDismissRequest = state::dismiss,
    modifier = Modifier.imePadding(),
    icon = { Icon(Icons.Rounded.Share, null) },
    title = { Text("Share “${offer.title}”") },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (state.ways.size > 1) {
                Choice(state.ways, state.way, { it.label }, { state.way = it })
                Spacer(Modifier.height(16.dp))
            }
            when (state.way) {
                ShareWay.TOGETHER -> TogetherOffer(state, offer)
                ShareWay.LINK -> LinkOffer(state, offer)
                ShareWay.FILE -> FileOffer(state, offer)
            }
        }
    },
    confirmButton = {
        when (state.way) {
            ShareWay.TOGETHER -> Button(state::invite, enabled = !offer.shared) { Text("Invite") }
            ShareWay.LINK -> Button(state::publish) { Text("Make a link") }
            ShareWay.FILE -> Button(state::export) { Text("Share") }
        }
    },
    dismissButton = { TextButton(state::dismiss) { Text("Cancel") } },
)

@Composable
private fun FileOffer(state: SharingState, offer: ShareOffer) {
    Text("Makes a file that opens in Collector as an editable copy. Anyone who gets the file can open it.")
    Spacer(Modifier.height(12.dp))
    Text(
        if (state.history) "Photo locations are left out." else "Left out: ${leftOut(state, offer)}.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Spacer(Modifier.height(16.dp))
    Option(
        "Original photos", if (offer.stickers == 0) "For re-editing stickers. There are none here." else "Stickers can be cut again, and whatever you cut away can be seen.",
        state.originals || state.history, enabled = !state.history && offer.stickers > 0,
    ) { state.originals = it }
    Option(
        "History", "Every change and when you made it, with deleted and hidden pieces, old names and original photos.",
        state.history,
    ) { state.history = it }
}

private fun leftOut(state: SharingState, offer: ShareOffer, forLink: Boolean = false): String {
    val parts = buildList {
        if (offer.hidden > 0) add(if (offer.hidden == 1) "1 hidden piece" else "${offer.hidden} hidden pieces")
        add("deleted pieces")
        if (offer.stickers > 0 && (forLink || !state.originals)) add("the photos your stickers were cut from")
        add("photo locations")
    }
    return parts.dropLast(1).joinToString() + " and " + parts.last()
}

@Composable
private fun TogetherOffer(state: SharingState, offer: ShareOffer) {
    if (offer.shared) return Text("This canvas is already shared. Open it to find the link and see who is there.")
    Text("Everyone with the link can change this canvas, and you see each other's changes at once. They join in the app or a browser.")
    Spacer(Modifier.height(16.dp))
    NameField(state)
    SectionLabel("Works for")
    Lifetimes(state)
    Spacer(Modifier.height(16.dp))
    val hidden = if (offer.hidden > 0) " Hidden pieces are included." else ""
    val cut = if (offer.stickers > 0) "the photos your stickers were cut from and " else ""
    Text(
        "It's encrypted on this device, and only the link can open it.$hidden Left out: ${cut}photo locations. Everyone keeps a copy when it ends.",
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
internal fun NameField(state: SharingState) = OutlinedTextField(
    state.name, state::rename, Modifier.fillMaxWidth(), label = { Text("Your name") }, singleLine = true, shape = RoundedCornerShape(24.dp),
    supportingText = { Text("Shown to the others while you're here") },
)

@Composable
private fun Lifetimes(state: SharingState) {
    Choice(SharingState.LIFETIMES, state.days, { if (it == LinkService.UNUSED_DAYS) "While used" else if (it == 1) "1 day" else "$it days" }, { state.days = it })
    if (state.days != LinkService.UNUSED_DAYS) return
    Spacer(Modifier.height(8.dp))
    Text("Ends if nobody opens it for ${LinkService.UNUSED_DAYS} days.", style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun LinkOffer(state: SharingState, offer: ShareOffer) {
    Text("Uploads a copy that anyone with the link can see in a browser or save and edit. Your later changes aren't sent.")
    SectionLabel("Works for")
    Lifetimes(state)
    Spacer(Modifier.height(16.dp))
    Text(
        "It's encrypted on this device, and only the link can open it. Left out: ${leftOut(state, offer, forLink = true)}.",
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Option(title: String, body: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, enabled, Role.Switch, onValueChange = onChange).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(16.dp))
        Switch(on, null, enabled = enabled)
    }
}

@Composable
private fun Working(state: SharingState, work: SharingWork) = AlertDialog(
    onDismissRequest = {},
    title = {
        Text(
            when (work) {
                SharingWork.EXPORT -> "Making the file"
                SharingWork.UPLOAD, SharingWork.INVITE -> "Making the link"
                SharingWork.JOIN -> "Joining"
                SharingWork.LEAVE -> "Leaving"
                SharingWork.REVOKE -> "Turning the link off"
                SharingWork.IMPORT, SharingWork.DOWNLOAD -> "Adding the collection"
            },
        )
    },
    text = {
        if (state.progress > 0f) LinearWavyProgressIndicator({ state.progress }, Modifier.fillMaxWidth()) else LinearWavyProgressIndicator(Modifier.fillMaxWidth())
    },
    confirmButton = { TextButton(state::cancel) { Text("Cancel") } },
)
