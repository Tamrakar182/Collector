package np.com.manjultamrakar.collector.editor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.GroupWork
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import np.com.manjultamrakar.collector.app.LocalGraph
import np.com.manjultamrakar.collector.app.PlatformBackHandler
import np.com.manjultamrakar.collector.app.Screen
import np.com.manjultamrakar.collector.app.rememberCamera
import np.com.manjultamrakar.collector.app.rememberPhotoPicker
import np.com.manjultamrakar.collector.design.CollectionTheme
import np.com.manjultamrakar.collector.design.MorphIconButton
import np.com.manjultamrakar.collector.design.SpringWeightText
import np.com.manjultamrakar.collector.library.RenameDialog
import kotlinx.coroutines.delay

private enum class Sheet { LAYERS, APPEARANCE, STYLE, LIVE }
private enum class Bar { MAIN, CREATE, SELECTION }

@Composable
fun EditorScreen(editor: EditorState, shared: SharedTransitionScope, visibility: AnimatedVisibilityScope) {
    val graph = LocalGraph.current
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var renaming by remember { mutableStateOf(false) }
    val picker = rememberPhotoPicker { editor.importPhotos(it) }
    val camera = rememberCamera(editor::importCapture)

    PlatformBackHandler {
        when {
            editor.tools.back() -> Unit
            editor.selection.isNotEmpty() || editor.multiSelect -> { editor.select(emptySet()); if (editor.multiSelect) editor.toggleMultiSelect() }
            else -> graph.state.show(Screen.Library)
        }
    }

    CollectionTheme(editor.document.appearance.theme) {
        val motion = MaterialTheme.motionScheme
        with(shared) {
            Box(
                Modifier.fillMaxSize()
                    .sharedBounds(rememberSharedContentState("collection-${editor.document.id}"), visibility, clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(32.dp))),
            ) {
                CanvasView(editor, Modifier.fillMaxSize())
                editor.live?.let { PeopleOverlay(editor, it) }
                if (editor.document.elements.isEmpty() && editor.importing == null && !editor.tools.open) EmptyHint(Modifier.align(Alignment.Center), picker)

                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    AnimatedVisibility(
                        !editor.interacting, Modifier.align(Alignment.TopCenter),
                        enter = slideInVertically(motion.defaultSpatialSpec()) { -it } + fadeIn(motion.fastEffectsSpec()),
                        exit = slideOutVertically(motion.defaultSpatialSpec()) { -it } + fadeOut(motion.fastEffectsSpec()),
                    ) { TopBar(editor, { renaming = true }, { sheet = it }) }

                    AnimatedVisibility(
                        !editor.interacting, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                        enter = slideInVertically(motion.defaultSpatialSpec()) { it * 2 } + fadeIn(motion.fastEffectsSpec()),
                        exit = slideOutVertically(motion.defaultSpatialSpec()) { it * 2 } + fadeOut(motion.fastEffectsSpec()),
                    ) {
                        AnimatedContent(
                            if (editor.selection.isNotEmpty()) Bar.SELECTION else if (editor.tools.open) Bar.CREATE else Bar.MAIN,
                            transitionSpec = {
                                (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), .8f)) togetherWith
                                    (fadeOut(motion.fastEffectsSpec()) + scaleOut(motion.defaultSpatialSpec(), .8f))
                            },
                            contentAlignment = Alignment.Center,
                        ) { bar ->
                            when (bar) {
                                Bar.SELECTION -> SelectionBar(editor) { sheet = Sheet.STYLE }
                                Bar.CREATE -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ToolOptions(editor)
                                    CreateBar(editor)
                                }
                                Bar.MAIN -> MainBar(editor, picker, camera) { sheet = it }
                            }
                        }
                    }
                    ZoomBadge(editor, Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp))
                    editor.importing?.let { ImportBadge(it, Modifier.align(Alignment.TopCenter).padding(top = 76.dp)) }
                    if (editor.saveFailed) {
                        Surface(Modifier.align(Alignment.TopCenter).padding(24.dp, 76.dp), RoundedCornerShape(20.dp), MaterialTheme.colorScheme.errorContainer) {
                            Text("Your last change couldn't be saved. Check that this device has free space, then reopen the collection.", Modifier.padding(16.dp))
                        }
                    }
                    if (graph.settings.value.inspector) DebugInspector(editor, Modifier.align(Alignment.CenterStart))
                }
                ContextMenu(editor, picker) { sheet = Sheet.STYLE }
                AnimatedContent(
                    editor.cutting,
                    transitionSpec = { (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), .92f)) togetherWith fadeOut(motion.fastEffectsSpec()) },
                ) { if (it != null) CutoutScreen(editor, it) }
                AnimatedContent(
                    editor.exporting,
                    transitionSpec = { (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), .92f)) togetherWith fadeOut(motion.fastEffectsSpec()) },
                ) { if (it != null) ExportScreen(editor, it) }
                AnimatedContent(
                    editor.tools.writing,
                    transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                ) { if (it != null) WritingScreen(editor, it) }
            }
        }
        when (sheet) {
            Sheet.LAYERS -> LayersSheet(editor) { sheet = null }
            Sheet.APPEARANCE -> AppearanceSheet(editor) { sheet = null }
            Sheet.STYLE -> StyleSheet(editor) { sheet = null }
            Sheet.LIVE -> editor.live?.let { LiveSheet(editor, it) { sheet = null } }
            null -> Unit
        }
        if (editor.inspecting) InspectorSheet(editor) { editor.inspecting = false }
        if (renaming) RenameDialog(editor.document.title, { renaming = false }) { editor.rename(it); renaming = false }
    }
}

@Composable
private fun TopBar(editor: EditorState, onRename: () -> Unit, open: (Sheet) -> Unit) {
    val graph = LocalGraph.current
    var menu by remember { mutableStateOf(false) }
    val pill = RoundedCornerShape(50)
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Surface(shape = pill, color = container, shadowElevation = 2.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MorphIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back to library", { graph.state.show(Screen.Library) })
                Text(
                    editor.document.title,
                    Modifier.weight(1f, fill = false).clickable(onClickLabel = "Rename", onClick = onRename).padding(start = 4.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        } }
        editor.live?.let { LiveBadge(it) { open(Sheet.LIVE) } }
        Surface(shape = pill, color = container, shadowElevation = 2.dp) {
            Row {
                MorphIconButton(Icons.AutoMirrored.Rounded.Undo, "Undo", { editor.undo() }, enabled = editor.canUndo)
                MorphIconButton(Icons.AutoMirrored.Rounded.Redo, "Redo", { editor.redo() }, enabled = editor.canRedo)
                Box {
                    MorphIconButton(Icons.Rounded.MoreVert, "More", { menu = true })
                    DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(24.dp)) {
                        val sharing = graph.state.sharing
                        if (sharing.canLink) Entry(if (editor.live == null) "Edit together" else "People and link", Icons.Rounded.Group) {
                            menu = false
                            if (editor.live == null) sharing.start(editor.document.id, together = true) else open(Sheet.LIVE)
                        }
                        Entry("Rename", Icons.Rounded.Edit) { menu = false; onRename() }
                        Entry("Colours and background", Icons.Rounded.Palette) { menu = false; open(Sheet.APPEARANCE) }
                        Entry("Layers", Icons.Rounded.Layers) { menu = false; open(Sheet.LAYERS) }
                        Entry("Select all", Icons.Rounded.SelectAll, editor.document.elements.isNotEmpty()) { menu = false; editor.selectAll() }
                        Entry("Back to the start", Icons.Rounded.Home) { menu = false; editor.returnToOrigin() }
                        val on = graph.settings.value.inspector
                        Entry(if (on) "Hide performance" else "Show performance", Icons.Rounded.Speed) { menu = false; graph.settings.update { it.copy(inspector = !on) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Entry(text: String, icon: ImageVector, enabled: Boolean = true, action: () -> Unit) =
    DropdownMenuItem({ Text(text) }, action, leadingIcon = { Icon(icon, null) }, enabled = enabled)

@Composable
private fun MainBar(editor: EditorState, picker: (() -> Unit)?, camera: (() -> Unit)?, open: (Sheet) -> Unit) {
    HorizontalFloatingToolbar(
        expanded = true,
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
        expandedShadowElevation = 4.dp,
    ) {
        IconToggleButton(editor.multiSelect, { editor.toggleMultiSelect() }, IconButtonDefaults.toggleableShapes(), colors = IconButtonDefaults.filledIconToggleButtonColors(containerColor = androidx.compose.ui.graphics.Color.Transparent)) {
            Icon(Icons.Rounded.LibraryAddCheck, "Select several")
        }
        MorphIconButton(Icons.Rounded.Draw, "Write and draw", { editor.tools.show() })
        if (picker != null) {
            FilledIconButton(picker, IconButtonDefaults.shapes(), Modifier.padding(horizontal = 4.dp).size(72.dp, 52.dp)) {
                Icon(Icons.Rounded.AddPhotoAlternate, "Add photos", Modifier.size(28.dp))
            }
        }
        if (camera != null) MorphIconButton(Icons.Rounded.PhotoCamera, "Take a photo", camera)
        MorphIconButton(Icons.Rounded.Palette, "Colours and background", { open(Sheet.APPEARANCE) })
        MorphIconButton(Icons.Rounded.ZoomOutMap, "Fit everything", { editor.fitAll() })
    }
}

@Composable
private fun SelectionBar(editor: EditorState, onStyle: () -> Unit) {
    val graph = LocalGraph.current
    val items = editor.selected
    val locked = items.isNotEmpty() && items.all { it.locked }
    HorizontalFloatingToolbar(
        expanded = true,
        colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
        expandedShadowElevation = 4.dp,
    ) {
        if (editor.multiSelect) SpringWeightText("${items.size}", MaterialTheme.typography.titleLarge, 900, Modifier.padding(horizontal = 8.dp), from = 500)
        items.singleOrNull()?.takeIf(editor::canCut)?.let {
            val isSticker = editor.sticker(it) != null
            MorphIconButton(if (isSticker) Icons.Rounded.Edit else Icons.Rounded.ContentCut, if (isSticker) "Edit cutout" else "Cut out", { editor.startCutout() })
        }
        items.singleOrNull()?.takeIf(editor.tools::canWrite)?.let { MorphIconButton(Icons.Rounded.Edit, "Edit text", { editor.tools.edit(it) }) }
        items.singleOrNull()?.let(editor.tools::linkOf)?.let { link ->
            val browser = LocalUriHandler.current
            MorphIconButton(Icons.AutoMirrored.Rounded.OpenInNew, "Open ${link.host}", {
                editor.tools.opened()
                try { browser.openUri(link.url) } catch (_: IllegalArgumentException) { graph.state.say("Nothing on this device can open that link") }
            })
        }
        if (items.any(editor::canStyle)) MorphIconButton(Icons.Rounded.AutoAwesome, "Style", onStyle)
        MorphIconButton(Icons.Rounded.ContentCopy, "Duplicate", { editor.duplicate() })
        MorphIconButton(Icons.Rounded.VerticalAlignTop, "Bring to front", { editor.moveLayer(LayerMove.FRONT) })
        MorphIconButton(Icons.Rounded.VerticalAlignBottom, "Send to back", { editor.moveLayer(LayerMove.BACK) })
        if (items.size > 1) MorphIconButton(if (editor.isGroup) Icons.Rounded.Workspaces else Icons.Rounded.GroupWork, if (editor.isGroup) "Ungroup" else "Group", { editor.toggleGroup() })
        if (locked) MorphIconButton(if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, if (locked) "Unlock" else "Lock", { editor.toggleLock() })
        if (items.size == 1 && !editor.multiSelect) MorphIconButton(Icons.Rounded.Tune, "Adjust", { editor.inspecting = true })
        MorphIconButton(Icons.Rounded.Delete, "Delete", { editor.delete() }, enabled = !locked)
    }
}

@Composable
private fun ContextMenu(editor: EditorState, picker: (() -> Unit)?, onStyle: () -> Unit) {
    val (at, element) = editor.menuAt ?: return
    val close = { editor.menuAt = null }
    Box(Modifier.offset { IntOffset(at.x.toInt(), at.y.toInt()) }) {
        DropdownMenu(true, close, shape = RoundedCornerShape(24.dp)) {
            if (element != null) {
                val locked = editor.selected.all { it.locked }
                editor.selected.singleOrNull()?.takeIf(editor::canCut)?.let {
                    val sticker = editor.sticker(it) != null
                    Entry(if (sticker) "Edit cutout" else "Cut out", if (sticker) Icons.Rounded.Edit else Icons.Rounded.ContentCut) { close(); editor.startCutout() }
                    if (sticker) Entry("Style", Icons.Rounded.AutoAwesome) { close(); onStyle() }
                }
                if (editor.selected.any(editor::canStyle) && editor.selected.none { editor.sticker(it) != null }) Entry("Style", Icons.Rounded.AutoAwesome) { close(); onStyle() }
                if (editor.selected.size > 1) Entry(if (editor.isGroup) "Ungroup" else "Group", Icons.Rounded.GroupWork) { close(); editor.toggleGroup() }
                Entry("Duplicate", Icons.Rounded.ContentCopy) { close(); editor.duplicate() }
                Entry("Bring forward", Icons.Rounded.VerticalAlignTop) { close(); editor.moveLayer(LayerMove.FORWARD) }
                Entry("Send backward", Icons.Rounded.VerticalAlignBottom) { close(); editor.moveLayer(LayerMove.BACKWARD) }
                if (editor.selected.singleOrNull()?.let(editor::canExport) == true) Entry("Export", Icons.Rounded.IosShare) { close(); editor.startExport() }
                Entry("Zoom to this", Icons.Rounded.CenterFocusStrong) { close(); editor.fitSelection() }
                Entry(if (locked) "Unlock" else "Lock", if (locked) Icons.Rounded.LockOpen else Icons.Rounded.Lock) { close(); editor.toggleLock() }
                Entry("Delete", Icons.Rounded.Delete, !locked) { close(); editor.delete() }
            } else {
                if (picker != null) Entry("Add photos", Icons.Rounded.AddPhotoAlternate) { close(); picker() }
                Entry("Select all", Icons.Rounded.SelectAll, editor.document.elements.isNotEmpty()) { close(); editor.selectAll() }
                Entry("Fit everything", Icons.Rounded.ZoomOutMap) { close(); editor.fitAll() }
            }
        }
    }
}

@Composable
private fun EmptyHint(modifier: Modifier, picker: (() -> Unit)?) = Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    SpringWeightText("All yours", MaterialTheme.typography.displaySmall, 900, from = 300, color = MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.height(8.dp))
    Text(
        if (picker != null) "Drop some photos anywhere. It goes on forever in every direction." else "It goes on forever in every direction.",
        Modifier.width(260.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
private fun ZoomBadge(editor: EditorState, modifier: Modifier) {
    val percent by remember(editor) { derivedStateOf { editor.zoomPercent } }
    var shown by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(percent) {
        if (percent == 0) return@LaunchedEffect
        if (first) { first = false; return@LaunchedEffect }
        shown = true
        delay(700)
        shown = false
    }
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    AnimatedVisibility(shown && editor.interacting, modifier, enter = fadeIn(effects), exit = fadeOut(effects)) {
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.inverseSurface) {
            Text("$percent%", Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun ImportBadge(progress: Pair<Int, Int>, modifier: Modifier) =
    Surface(modifier, RoundedCornerShape(50), MaterialTheme.colorScheme.primaryContainer, shadowElevation = 3.dp) {
        Row(Modifier.padding(start = 8.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            LoadingIndicator()
            Text("${progress.first} of ${progress.second}", style = MaterialTheme.typography.titleSmall)
        }
    }
