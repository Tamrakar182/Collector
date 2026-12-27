package np.com.manjultamrakar.collector.sharing

import np.com.manjultamrakar.collector.app.AppGraph
import np.com.manjultamrakar.collector.imaging.isSolid
import np.com.manjultamrakar.collector.links.RoomAddress
import np.com.manjultamrakar.collector.model.CanvasElement
import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.ContentChanged
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.ElementRegistry
import np.com.manjultamrakar.collector.model.ElementsAdded
import np.com.manjultamrakar.collector.model.ElementsRemoved
import np.com.manjultamrakar.collector.model.ElementsReplaced
import np.com.manjultamrakar.collector.model.StickerContent
import np.com.manjultamrakar.collector.portable.RoomPhotos
import np.com.manjultamrakar.collector.storage.Membership
import okio.ByteString.Companion.decodeBase64
import okio.Path

internal const val SHARED_SIDE = 2048

internal fun Membership.address(): RoomAddress? = secret.decodeBase64()?.let { RoomAddress.forEditing(id, it) }

internal fun ElementRegistry.shownAssets(element: CanvasElement): Set<String> = when (val content = decode(element)) {
    null -> emptySet()
    is StickerContent -> setOf(content.cutId)
    else -> content.assetIds
}

internal fun ElementRegistry.shownAssets(operation: CanvasOperation, state: DocumentState): Set<String> {
    val added = when (val p = operation.payload) {
        is ElementsAdded -> p.elements
        is ElementsReplaced -> p.after
        is ContentChanged -> p.changes.mapNotNull { c -> state.elements[c.id]?.copy(content = c.after) }
        is ElementsRemoved -> emptyList()
        else -> emptyList()
    }
    return added.flatMapTo(LinkedHashSet(), ::shownAssets)
}

internal fun AppGraph.sharedPhoto(id: String, to: Path, photos: RoomPhotos): Path? {
    val original = assets.original(id)
    val files = services.files
    if (!files.exists(original)) return null
    if (files.exists(to)) return to
    val info = services.codec.inspect(original)
    val isLarge = info == null || maxOf(info.width, info.height) > SHARED_SIDE
    if (!isLarge && photos.clean(original, to)) return to
    val image = services.codec.decode(original, SHARED_SIDE, drawable = true) ?: return null
    files.write(to) { write(services.codec.portable(image, transparent = !image.isSolid()).bytes) }
    return to
}
