@file:OptIn(ExperimentalForeignApi::class)

package np.com.manjultamrakar.collector.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.uikit.LocalUIViewController
import np.com.manjultamrakar.collector.storage.newId
import kotlinx.cinterop.ExperimentalForeignApi
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.Source
import okio.ForwardingSource
import platform.Foundation.NSItemProvider
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationSelectionOrdered
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.Foundation.writeToFile
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.exportedTypeWithIdentifier
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_group_create
import platform.darwin.dispatch_group_enter
import platform.darwin.dispatch_group_leave
import platform.darwin.dispatch_group_notify

@Composable
actual fun rememberPhotoPicker(onPicked: (List<PickedPhoto>) -> Unit): (() -> Unit)? {
    val host = LocalUIViewController.current
    val callback by rememberUpdatedState(onPicked)
    val delegate = remember { PhotoPickerDelegate { callback(it) } }
    return remember(host, delegate) {
        {
            val configuration = PHPickerConfiguration().apply {
                filter = PHPickerFilter.imagesFilter
                selectionLimit = 0
                selection = PHPickerConfigurationSelectionOrdered
            }
            val picker = PHPickerViewController(configuration)
            picker.delegate = delegate
            host.presentViewController(picker, animated = true, completion = null)
        }
    }
}

private class PhotoPickerDelegate(private val onPicked: (List<PickedPhoto>) -> Unit) : NSObject(), PHPickerViewControllerDelegateProtocol {
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, null)
        val providers = didFinishPicking.mapNotNull { (it as? PHPickerResult)?.itemProvider }
        if (providers.isEmpty()) return
        val files = arrayOfNulls<Path>(providers.size)
        val group = dispatch_group_create()
        providers.forEachIndexed { i, provider ->
            dispatch_group_enter(group)
            provider.copyImage { path ->
                files[i] = path
                dispatch_group_leave(group)
            }
        }
        dispatch_group_notify(group, dispatch_get_main_queue()) {
            onPicked(files.map { path -> PickedPhoto { path?.let(::temporarySource) } })
        }
    }

    private fun NSItemProvider.copyImage(done: (Path?) -> Unit) {
        loadFileRepresentationForTypeIdentifier("public.image") { url, _ ->
            done(
                url?.path?.let { from ->
                    try {
                        temporaryFile().also { FileSystem.SYSTEM.copy(from.toPath(), it) }
                    } catch (_: okio.IOException) {
                        null
                    }
                },
            )
        }
    }
}

@Composable
actual fun rememberCollectionPicker(onPicked: (PickedFile) -> Unit): () -> Unit {
    val host = LocalUIViewController.current
    val callback by rememberUpdatedState(onPicked)
    val delegate = remember { FilePickerDelegate { callback(it) } }
    return remember(host, delegate) {
        {
            val type = UTType.exportedTypeWithIdentifier(COLLECTION_TYPE)
            val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(type), asCopy = true)
            picker.delegate = delegate
            host.presentViewController(picker, animated = true, completion = null)
        }
    }
}

private const val COLLECTION_TYPE = "np.com.manjultamrakar.collector.collection"

private class FilePickerDelegate(private val onPicked: (PickedFile) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        val path = (didPickDocumentsAtURLs.firstOrNull() as? NSURL)?.path?.toPath() ?: return
        onPicked(PickedFile { temporarySource(path) })
    }
}

@Composable
actual fun rememberCamera(onCaptured: (PickedPhoto) -> Unit): (() -> Unit)? {
    val host = LocalUIViewController.current
    val callback by rememberUpdatedState(onCaptured)
    val delegate = remember { CameraDelegate { callback(it) } }
    return remember(host, delegate) {
        val camera = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
        if (!UIImagePickerController.isSourceTypeAvailable(camera)) null else ({
            val picker = UIImagePickerController()
            picker.sourceType = camera
            picker.delegate = delegate
            host.presentViewController(picker, animated = true, completion = null)
        })
    }
}

private class CameraDelegate(private val onCaptured: (PickedPhoto) -> Unit) :
    NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
    override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
        picker.dismissViewControllerAnimated(true, null)
        val image = didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage ?: return
        val path = temporaryFile()
        val saved = UIImageJPEGRepresentation(image, .95)?.writeToFile(path.toString(), atomically = true) == true
        dispatch_async(dispatch_get_main_queue()) { onCaptured(PickedPhoto { if (saved) temporarySource(path) else null }) }
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) = picker.dismissViewControllerAnimated(true, null)
}

private fun temporaryFile() = NSTemporaryDirectory().toPath() / "import-${newId()}"

internal fun temporarySource(path: Path): Source = object : ForwardingSource(FileSystem.SYSTEM.source(path)) {
    override fun close() {
        super.close()
        FileSystem.SYSTEM.delete(path, mustExist = false)
    }
}
