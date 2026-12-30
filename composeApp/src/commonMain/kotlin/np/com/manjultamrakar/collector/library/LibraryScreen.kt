package np.com.manjultamrakar.collector.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import np.com.manjultamrakar.collector.app.IO
import np.com.manjultamrakar.collector.app.LocalGraph
import np.com.manjultamrakar.collector.app.PickedPhoto
import np.com.manjultamrakar.collector.app.PlatformBackHandler
import np.com.manjultamrakar.collector.app.Screen
import np.com.manjultamrakar.collector.app.rememberCollectionPicker
import np.com.manjultamrakar.collector.app.rememberPhotoPicker
import np.com.manjultamrakar.collector.design.Choice
import np.com.manjultamrakar.collector.design.CollectionTheme
import np.com.manjultamrakar.collector.design.CoverKinds
import np.com.manjultamrakar.collector.design.CoverShapePicker
import np.com.manjultamrakar.collector.design.CuratedThemes
import np.com.manjultamrakar.collector.design.LocalReducedMotion
import np.com.manjultamrakar.collector.design.MorphIconButton
import np.com.manjultamrakar.collector.design.SectionLabel
import np.com.manjultamrakar.collector.design.SpringWeightText
import np.com.manjultamrakar.collector.design.ThemePicker
import np.com.manjultamrakar.collector.design.morphingShape
import np.com.manjultamrakar.collector.design.polygon
import np.com.manjultamrakar.collector.design.pressShape
import np.com.manjultamrakar.collector.model.ShapeKind
import np.com.manjultamrakar.collector.model.DocumentAppearance
import np.com.manjultamrakar.collector.storage.DocumentSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.time.Clock

@Composable
fun LibraryScreen(state: LibraryState, shared: SharedTransitionScope, visibility: AnimatedVisibilityScope) {
    val graph = LocalGraph.current
    val settings = graph.settings.value
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var photos by remember { mutableStateOf<List<PickedPhoto>>(emptyList()) }
    var renaming by remember { mutableStateOf<DocumentSummary?>(null) }
    var deleting by remember { mutableStateOf<List<DocumentSummary>>(emptyList()) }
    val filePicker = rememberCollectionPicker(graph.state.sharing::import)
    val picker = rememberPhotoPicker { photos = it; creating = true }
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val items = state.visible

    PlatformBackHandler(menuOpen || state.searching) {
        if (menuOpen) menuOpen = false else { state.searching = false; state.query = "" }
    }

    Box(Modifier.fillMaxSize()) {
        LazyVerticalStaggeredGrid(
            columns = if (settings.listLayout) StaggeredGridCells.Adaptive(340.dp) else StaggeredGridCells.Adaptive(158.dp),
            contentPadding = PaddingValues(16.dp, safe.calculateTopPadding() + 8.dp, 16.dp, safe.calculateBottomPadding() + 112.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalItemSpacing = 12.dp,
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "header", span = StaggeredGridItemSpan.FullLine) { Header(state, items.size) }
            if (state.collections != null && items.isEmpty()) {
                item(key = "empty", span = StaggeredGridItemSpan.FullLine) { Empty(state) { creating = true } }
            }
            if (state.shelf == Shelf.TRASH && items.isNotEmpty()) {
                item(key = "empty-trash", span = StaggeredGridItemSpan.FullLine) {
                    TextButton({ deleting = items }) { Icon(Icons.Rounded.DeleteForever, null); Spacer(Modifier.width(8.dp)); Text("Empty trash") }
                }
            }
            itemsIndexed(items, key = { _, it -> it.id }) { _, item ->
                CollectionTheme(item.appearance.theme) {
                    CollectionCard(
                        item, settings.listLayout, state, shared, visibility,
                        onRename = { renaming = item }, onDelete = { deleting = listOf(item) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }

        FloatingActionButtonMenu(
            expanded = menuOpen,
            button = {
                ToggleFloatingActionButton(menuOpen, { menuOpen = it }) {
                    val icon = if (checkedProgress > .5f) Icons.Rounded.Close else Icons.Rounded.Add
                    Icon(rememberVectorPainter(icon), if (menuOpen) "Close menu" else "Create", Modifier.animateIcon({ checkedProgress }))
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding(),
        ) {
            if (picker != null) {
                FloatingActionButtonMenuItem(
                    { menuOpen = false; picker() }, { Text("Import photos") }, { Icon(Icons.Rounded.AddPhotoAlternate, null) },
                )
            }
            FloatingActionButtonMenuItem(
                { menuOpen = false; filePicker() }, { Text("Open a Collector file") }, { Icon(Icons.Rounded.FileOpen, null) },
            )
            if (graph.state.sharing.canLink) {
                FloatingActionButtonMenuItem(
                    { menuOpen = false; graph.state.sharing.startOpening() }, { Text("Open a link") }, { Icon(Icons.Rounded.Link, null) },
                )
            }
            FloatingActionButtonMenuItem(
                { menuOpen = false; photos = emptyList(); creating = true }, { Text("Blank canvas") }, { Icon(Icons.Rounded.Dashboard, null) },
            )
        }
    }

    if (creating) {
        CreateSheet(photos.size, onDismiss = { creating = false; photos = emptyList() }) { title, appearance ->
            creating = false
            state.create(title, appearance, photos)
            photos = emptyList()
        }
    }
    renaming?.let { item ->
        RenameDialog(item.title, { renaming = null }) { state.rename(item.id, it); renaming = null }
    }
    if (deleting.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { deleting = emptyList() },
            icon = { Icon(Icons.Rounded.DeleteForever, null) },
            title = { Text(if (deleting.size == 1) "Delete “${deleting[0].title}” forever?" else "Delete ${deleting.size} collections forever?") },
            text = { Text("The canvas, its photos and its whole history go. This can't be undone.") },
            confirmButton = {
                Button(
                    { state.deleteForever(deleting.map { it.id }); deleting = emptyList() },
                    colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError),
                ) { Text("Delete forever") }
            },
            dismissButton = { TextButton({ deleting = emptyList() }) { Text("Keep") } },
        )
    }
}

@Composable
private fun Header(state: LibraryState, count: Int) {
    val graph = LocalGraph.current
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.End) {
            MorphIconButton(Icons.Rounded.Search, "Search", { state.searching = !state.searching; if (!state.searching) state.query = "" })
            val list = graph.settings.value.listLayout
            MorphIconButton(
                if (list) Icons.Rounded.GridView else Icons.Rounded.ViewAgenda, if (list) "Show as grid" else "Show as list",
                { graph.settings.update { it.copy(listLayout = !it.listLayout) } },
            )
            MorphIconButton(Icons.Rounded.Settings, "Settings", { graph.state.show(Screen.Settings) })
        }
        Row(Modifier.padding(start = 4.dp, top = 12.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            SpringWeightText("Collector", MaterialTheme.typography.displayMedium, 900, Modifier.weight(1f, fill = false), from = 300, color = colors.onSurface, maxLines = 1)
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.size(52.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(colors.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) { SpringWeightText("$count", MaterialTheme.typography.titleLarge, 900, color = colors.onTertiaryContainer) }
        }
        AnimatedVisibility(state.searching) {
            val focus = remember { FocusRequester() }
            TextField(
                state.query, { state.query = it },
                Modifier.fillMaxWidth().padding(bottom = 12.dp).focusRequester(focus),
                placeholder = { Text("Find a collection") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (state.query.isNotEmpty()) IconButton({ state.query = "" }) { Icon(Icons.Rounded.Close, "Clear") } },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        }
        Choice(Shelf.entries, state.shelf, { it.label }, { state.shelf = it })
    }
}

@Composable
private fun Empty(state: LibraryState, onCreate: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val searching = state.query.isNotBlank()
    val (title, body) = when {
        searching -> "Nothing by that name" to "Try fewer letters, or look on another shelf."
        state.shelf == Shelf.FAVORITES -> "No favourites yet" to "Tap the heart on a collection to keep it here."
        state.shelf == Shelf.ARCHIVE -> "Archive is empty" to "Put finished collections away here."
        state.shelf == Shelf.TRASH -> "Trash is empty" to "Deleted collections wait here until you empty it."
        else -> "Start a pile" to "Photos, scraps, small finds. Drop them on a canvas that never runs out."
    }
    Column(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(264.dp, 220.dp)) {
            Piece(MaterialShapes.Flower, colors.primaryContainer, 148, 0, 30, -12f)
            Piece(MaterialShapes.Cookie9Sided, colors.tertiary, 108, 132, 0, 10f)
            Piece(MaterialShapes.Clover4Leaf, colors.secondary, 84, 172, 116, 18f)
            Piece(MaterialShapes.Arch, colors.primary, 78, 88, 112, -6f)
        }
        Spacer(Modifier.height(24.dp))
        SpringWeightText(title, MaterialTheme.typography.headlineLarge, 900, from = 400, color = colors.onSurface)
        Spacer(Modifier.height(8.dp))
        Text(body, Modifier.width(280.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (state.shelf == Shelf.ALL && !searching) {
            Spacer(Modifier.height(24.dp))
            Button(onCreate, ButtonDefaults.shapes(), contentPadding = PaddingValues(horizontal = 28.dp, vertical = 16.dp)) { Text("New collection") }
        }
    }
}

@Composable
private fun Piece(shape: androidx.graphics.shapes.RoundedPolygon, color: Color, size: Int, x: Int, y: Int, tilt: Float) {
    var landed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { landed = true }
    val p by animateFloatAsState(if (landed || LocalReducedMotion.current) 1f else 0f, MaterialTheme.motionScheme.slowSpatialSpec())
    Box(
        Modifier.offset(x.dp, y.dp).size(size.dp)
            .graphicsLayer { scaleX = .5f + .5f * p; scaleY = scaleX; alpha = p.coerceIn(0f, 1f); rotationZ = tilt + (1 - p) * 40 }
            .clip(shape.toShape()).background(color),
    )
}

@Composable
private fun CollectionCard(
    item: DocumentSummary, list: Boolean, state: LibraryState,
    shared: SharedTransitionScope, visibility: AnimatedVisibilityScope,
    onRename: () -> Unit, onDelete: () -> Unit, modifier: Modifier,
) {
    val graph = LocalGraph.current
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    var menu by remember { mutableStateOf(false) }
    val rest = item.appearance.shownCover.polygon
    val cover = @Composable { m: Modifier ->
        Box(m.clip(pressShape(rest, if (item.appearance.shownCover == ShapeKind.ROUNDED) MaterialShapes.Cookie4Sided else MaterialShapes.Square, source))
            .background(item.appearance.background?.let { Color(it) } ?: colors.surface), contentAlignment = Alignment.Center) { Cover(item) }
    }
    with(shared) {
        Surface(
            modifier.fillMaxWidth()
                .sharedBounds(rememberSharedContentState("collection-${item.id}"), visibility, clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(32.dp)))
                .clip(RoundedCornerShape(32.dp))
                .combinedClickable(
                    source, androidx.compose.foundation.LocalIndication.current,
                    onLongClickLabel = "Options",
                    onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                    onClickLabel = "Open",
                ) { if (item.trashed) menu = true else graph.state.openCollection(item.id) },
            color = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
        ) {
            val actions = @Composable {
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Options for ${item.title}") }
                    CardMenu(menu, { menu = false }, item, state, onRename, onDelete)
                }
            }
            if (list) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    cover(Modifier.size(84.dp))
                    Spacer(Modifier.width(16.dp))
                    Titles(item, Modifier.weight(1f))
                    actions()
                }
            } else {
                Column {
                    cover(Modifier.padding(12.dp, 12.dp, 12.dp, 4.dp).fillMaxWidth().aspectRatio(1f))
                    Row(Modifier.padding(start = 18.dp, end = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Titles(item, Modifier.weight(1f))
                        actions()
                    }
                }
            }
        }
    }
}

@Composable
private fun Titles(item: DocumentSummary, modifier: Modifier) = Column(modifier) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(item.title, Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
        if (item.favorite) { Spacer(Modifier.width(6.dp)); Icon(Icons.Rounded.Favorite, "Favourite", Modifier.size(16.dp)) }
    }
    val pieces = when (item.elementCount) { 0 -> "Empty"; 1 -> "1 piece"; else -> "${item.elementCount} pieces" }
    Text("$pieces · ${ago(item.modifiedAt)}", style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.graphicsLayer { alpha = .8f })
}

@Composable
private fun Cover(item: DocumentSummary) {
    val graph = LocalGraph.current
    val image by produceState<ImageBitmap?>(null, item.id, item.previewVersion) {
        value = withContext(Dispatchers.IO) {
            graph.covers.path(item.id).takeIf(graph.services.files::exists)?.let { graph.services.codec.decode(it, 640) }
        }
    }
    val shown = image
    if (shown != null && item.elementCount > 0) {
        Image(shown, null, Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Crop)
    } else {
        Box(Modifier.fillMaxSize(.42f).rotate(-8f).clip(MaterialShapes.SoftBurst.toShape()).background(MaterialTheme.colorScheme.primary.copy(alpha = .85f)))
    }
}

@Composable
private fun CardMenu(open: Boolean, close: () -> Unit, item: DocumentSummary, state: LibraryState, onRename: () -> Unit, onDelete: () -> Unit) {
    val sharing = LocalGraph.current.state.sharing
    @Composable
    fun Entry(text: String, icon: ImageVector, action: () -> Unit) =
        DropdownMenuItem({ Text(text) }, { close(); action() }, leadingIcon = { Icon(icon, null) })
    DropdownMenu(open, close, shape = RoundedCornerShape(24.dp)) {
        if (item.trashed) {
            Entry("Restore", Icons.Rounded.RestoreFromTrash) { state.setTrashed(item.id, false) }
            Entry("Delete forever", Icons.Rounded.DeleteForever, onDelete)
        } else {
            Entry(if (item.favorite) "Remove favourite" else "Favourite", if (item.favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder) { state.setFavorite(item.id, !item.favorite) }
            Entry("Rename", Icons.Rounded.Edit, onRename)
            Entry("Duplicate", Icons.Rounded.ContentCopy) { state.duplicate(item) }
            if (sharing.canShare || sharing.canLink) Entry("Share", Icons.Rounded.Share) { sharing.start(item.id) }
            Entry(if (item.archived) "Unarchive" else "Archive", if (item.archived) Icons.Rounded.Unarchive else Icons.Rounded.Archive) { state.setArchived(item.id, !item.archived) }
            Entry("Move to trash", Icons.Rounded.Delete) { state.setTrashed(item.id, true) }
        }
    }
}

@Composable
private fun CreateSheet(photoCount: Int, onDismiss: () -> Unit, onCreate: (String, DocumentAppearance) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var theme by rememberSaveable { mutableStateOf(CuratedThemes.random().id) }
    var cover by rememberSaveable { mutableStateOf(CoverKinds.random()) }
    CollectionTheme(theme) {
        ModalBottomSheet(onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
            val colors = MaterialTheme.colorScheme
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CoverMark(cover, Modifier.size(132.dp))
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    title, { title = it.take(80) }, Modifier.fillMaxWidth(),
                    label = { Text("Name") }, placeholder = { Text("Untitled") }, singleLine = true, shape = RoundedCornerShape(24.dp),
                )
                SectionLabel("Colour", Modifier.fillMaxWidth())
                ThemePicker(theme, { theme = it })
                SectionLabel("Cover shape", Modifier.fillMaxWidth())
                CoverShapePicker(cover, { cover = it })
                Spacer(Modifier.height(28.dp))
                Button(
                    { onCreate(title, DocumentAppearance(theme = theme).withCover(cover)) }, ButtonDefaults.shapes(),
                    Modifier.fillMaxWidth().height(60.dp), colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
                ) {
                    Text(
                        when (photoCount) { 0 -> "Create"; 1 -> "Create with 1 photo"; else -> "Create with $photoCount photos" },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun CoverMark(cover: ShapeKind, modifier: Modifier) {
    var from by remember { mutableStateOf(cover) }
    var to by remember { mutableStateOf(cover) }
    if (cover != to) { from = to; to = cover }
    androidx.compose.runtime.key(from, to) {
        var on by remember { mutableStateOf(from == to) }
        LaunchedEffect(Unit) { on = true }
        Box(modifier.clip(morphingShape(from.polygon, to.polygon, on)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Box(Modifier.size(48.dp).clip(MaterialShapes.SoftBurst.toShape()).background(MaterialTheme.colorScheme.primaryContainer))
        }
    }
}

@Composable
fun RenameDialog(current: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var title by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename collection") },
        text = { OutlinedTextField(title, { title = it.take(80) }, singleLine = true, shape = RoundedCornerShape(24.dp)) },
        confirmButton = { Button({ onRename(title) }, enabled = title.isNotBlank()) { Text("Rename") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

private fun ago(at: Long): String {
    val minutes = (Clock.System.now().toEpochMilliseconds() - at) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        minutes < 60 * 24 -> "${minutes / 60}h ago"
        minutes < 60 * 24 * 30 -> "${minutes / 60 / 24}d ago"
        else -> "${minutes / 60 / 24 / 30}mo ago"
    }
}
