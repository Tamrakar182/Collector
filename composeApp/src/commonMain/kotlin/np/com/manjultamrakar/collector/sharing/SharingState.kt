package np.com.manjultamrakar.collector.sharing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import np.com.manjultamrakar.collector.analytics.Level
import np.com.manjultamrakar.collector.analytics.error
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.app.AppGraph
import np.com.manjultamrakar.collector.app.AppState
import np.com.manjultamrakar.collector.app.PickedFile
import np.com.manjultamrakar.collector.app.Screen
import np.com.manjultamrakar.collector.links.LinkAddress
import np.com.manjultamrakar.collector.links.LinkException
import np.com.manjultamrakar.collector.links.LinkProblem
import np.com.manjultamrakar.collector.links.LinkService
import np.com.manjultamrakar.collector.links.RoomAddress
import np.com.manjultamrakar.collector.portable.PortableException
import np.com.manjultamrakar.collector.portable.PortableFormat
import np.com.manjultamrakar.collector.portable.PortableProblem
import np.com.manjultamrakar.collector.storage.Membership
import np.com.manjultamrakar.collector.storage.SavedLink
import okio.ByteString.Companion.decodeBase64

enum class SharingWork { EXPORT, IMPORT, UPLOAD, DOWNLOAD, REVOKE, INVITE, JOIN, LEAVE }

enum class ShareWay(val label: String) { TOGETHER("Together"), LINK("Copy"), FILE("File") }

class SharingState(private val graph: AppGraph, private val app: AppState) {
    private val sharer by lazy { CollectionSharer(graph) }
    private var job: Job? = null

    private val tools = graph.services.links
    val canShare = graph.services.shareFile != null
    val canLink = tools != null
    val ways = ShareWay.entries.filter { if (it == ShareWay.FILE) canShare else canLink }

    var way by mutableStateOf(if (canLink) ShareWay.LINK else ShareWay.FILE)
    var days by mutableIntStateOf(DEFAULT_DAYS)
    var made by mutableStateOf<SavedLink?>(null)
        private set
    var links by mutableStateOf<List<SavedLink>>(emptyList())
        private set
    var opening by mutableStateOf<String?>(null)
        private set

    var offer by mutableStateOf<ShareOffer?>(null)
        private set
    var originals by mutableStateOf(false)
    var history by mutableStateOf(false)
    var work by mutableStateOf<SharingWork?>(null)
        private set
    var progress by mutableFloatStateOf(0f)
        private set

    fun start(id: String, together: Boolean = false) {
        if (offer != null || work != null) return
        if (together) way = ShareWay.TOGETHER
        graph.scope.launch {
            app.awaitImports()
            originals = false
            history = false
            loadLinks()
            offer = sharer.offer(id)
        }
    }

    fun dismiss() { offer = null }

    fun cancel() { job?.cancel() }

    fun export() {
        val chosen = offer ?: return
        val share = graph.services.shareFile ?: return
        val withOriginals = originals || history
        offer = null
        run(SharingWork.EXPORT) {
            val path = sharer.export(chosen.id, withOriginals, history) { progress = it }
            share(path, PortableFormat.MIME)
            app.library.reload()
        }
    }

    fun publish() {
        val chosen = offer ?: return
        offer = null
        run(SharingWork.UPLOAD) {
            made = sharer.publish(chosen.id, days) { progress = it }
            loadLinks()
        }
    }

    fun invite() {
        val chosen = offer ?: return
        offer = null
        run(SharingWork.INVITE) {
            val wasOpen = app.screen is Screen.Editor
            if (wasOpen) app.show(Screen.Library)
            try {
                made = sharer.invite(chosen.id, days) { progress = it }
                loadLinks()
            } catch (e: Throwable) {
                if (wasOpen) app.openCollection(chosen.id)
                throw e
            }
            app.openCollection(chosen.id)
        }
    }

    fun ownLink(membership: Membership) = links.firstOrNull { it.id == membership.id }

    fun leave(document: String, own: SavedLink?) = run(SharingWork.LEAVE) {
        if (own != null) sharer.revoke(own)
        app.show(Screen.Library)
        app.awaitImports()
        sharer.leave(document)
        loadLinks()
        app.library.reload()
        app.openCollection(document)
        app.say("This canvas is only yours now")
    }

    fun rename(name: String) = graph.settings.update { it.copy(name = name.take(NAME_LENGTH)) }

    val name get() = graph.settings.value.name

    fun addressOf(membership: Membership) = membership.address()?.on(membership.server).orEmpty()

    fun copy(address: String) {
        tools?.copy?.invoke(address)
        app.say("Link copied")
    }

    fun send(address: String) { tools?.share?.invoke(address) }

    fun addressOf(link: SavedLink) = if (link.edits) addressOf(Membership(link.id, link.server, link.secret)) else link.secret.decodeBase64()?.let { LinkAddress(link.id, it).on(link.server) }.orEmpty()

    fun show(link: SavedLink) { made = link }

    fun hideMade() { made = null }

    fun copy(link: SavedLink) = copy(addressOf(link))

    fun send(link: SavedLink) = send(addressOf(link))

    fun revoke(link: SavedLink) = run(SharingWork.REVOKE) {
        sharer.revoke(link)
        loadLinks()
        app.say("The link no longer works")
    }

    suspend fun loadLinks() {
        if (canLink) links = withContext(graph.storage) { graph.links.all() }
    }

    fun startOpening(link: String = "") {
        if (work != null) return app.say("Finish the current one first")
        offer = null
        made = null
        opening = link
    }

    fun visit(link: String) {
        if (work != null) return app.say("Finish the current one first")
        offer = null
        made = null
        addressIn(link)?.let { return open(it) }
        val room = roomIn(link) ?: return startOpening(link)
        graph.scope.launch { if (sharer.isMember(room)) join(room) else startOpening(link) }
    }

    fun stopOpening() { opening = null }

    fun addressIn(text: String) = tools?.let { LinkAddress.parse(text, it.server) }

    fun roomIn(text: String) = tools?.let { RoomAddress.parse(text, it.server) }

    fun join(address: RoomAddress) {
        opening = null
        run(SharingWork.JOIN) {
            val joined = sharer.join(address)
            app.library.reload()
            if (app.screen is Screen.Editor) app.show(Screen.Library)
            app.openCollection(joined.id, showAll = true)
        }
    }

    fun open(address: LinkAddress) {
        opening = null
        run(SharingWork.DOWNLOAD) { added(sharer.receive(address) { progress = it }) }
    }

    fun import(file: PickedFile) {
        if (work != null) return app.say("Finish the current one first")
        offer = null
        run(SharingWork.IMPORT) {
            added(sharer.import(file) { progress = it })
        }
    }

    private fun added(received: ReceivedCollection) {
        app.library.reload()
        if (received.isNew) app.say("Added “${received.title}”")
        if (app.screen is Screen.Editor) app.show(Screen.Library)
        app.openCollection(received.id, showAll = true)
    }

    private fun run(kind: SharingWork, block: suspend () -> Unit) {
        if (work != null) return
        work = kind
        progress = 0f
        job = graph.scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                graph.analytics.track("collection.cancelled") { "work" to kind }
                throw e
            } catch (e: LinkException) {
                graph.analytics.track("link.refused", Level.WARN) { "work" to kind; "problem" to e.problem }
                app.say(explain(kind, e.problem))
            } catch (e: PortableException) {
                graph.analytics.track("collection.refused", Level.WARN) { "work" to kind; "problem" to e.problem; token("detail", e.detail) }
                app.say(explain(kind, e.problem))
            } catch (e: Throwable) {
                graph.analytics.error("collection.failed", e) { "work" to kind }
                app.say(
                    when (kind) {
                        SharingWork.EXPORT -> "Couldn't make the file. There may not be enough space."
                        SharingWork.UPLOAD, SharingWork.INVITE -> "Couldn't make the link. There may not be enough space."
                        SharingWork.LEAVE -> "Couldn't leave this canvas"
                        SharingWork.REVOKE -> "Couldn't turn the link off"
                        SharingWork.IMPORT, SharingWork.DOWNLOAD, SharingWork.JOIN -> "Couldn't open this. Nothing was added."
                    },
                )
            } finally {
                work = null
                job = null
            }
        }
    }

    private fun explain(kind: SharingWork, problem: LinkProblem) = when (problem) {
        LinkProblem.OFFLINE -> "Couldn't reach the server. Check your connection and try again."
        LinkProblem.BUSY -> if (kind == SharingWork.UPLOAD || kind == SharingWork.INVITE) "Too many links were made. Try again later, or share a file instead." else "The server is busy. Try again later."
        LinkProblem.FULL -> "There's no room for more links right now. Share a file instead."
        LinkProblem.TOO_LARGE -> "This collection is too big for a link. Share a file instead."
        LinkProblem.GONE -> if (kind == SharingWork.DOWNLOAD || kind == SharingWork.JOIN) "This link has expired or was turned off" else "The upload was interrupted. Try again."
        LinkProblem.WRONG_KEY -> "This link is incomplete or was changed. Copy all of it and try again."
        LinkProblem.UNEXPECTED -> "The server gave an answer Collector doesn't understand. Try again later."
    }

    private fun explain(kind: SharingWork, problem: PortableProblem) = when {
        problem == PortableProblem.BROKEN_HISTORY -> "This collection's history can't be shared. Try again without it."
        kind == SharingWork.UPLOAD -> "Couldn't make the link. One of the pieces can't be read."
        kind == SharingWork.EXPORT && problem == PortableProblem.TOO_LARGE -> "This collection is too big for one file"
        kind == SharingWork.EXPORT -> "Couldn't make the file. One of the pieces can't be read."
        problem == PortableProblem.NOT_COLLECTOR -> "That isn't a Collector file"
        problem == PortableProblem.NEWER -> "This file needs a newer version of Collector"
        problem == PortableProblem.TOO_LARGE -> "This file is too big to open. Nothing was added."
        else -> "This file is damaged. Nothing was added."
    }

    companion object {
        val LIFETIMES = listOf(LinkService.UNUSED_DAYS, 1, 7, 30)
        const val DEFAULT_DAYS = LinkService.UNUSED_DAYS
        const val NAME_LENGTH = 24
    }
}
