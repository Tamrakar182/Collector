@file:OptIn(ExperimentalWasmJsInterop::class)

package np.com.manjultamrakar.collector.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import np.com.manjultamrakar.collector.web.readNow
import okio.Buffer
import okio.IOException
import org.w3c.files.Blob

private const val PHOTOS = "image/jpeg,image/png,image/webp,image/gif"

private fun choose(accept: String, many: Boolean, onFile: (Blob) -> Unit, onEnd: () -> Unit): Unit = js(
    """{
        const input = document.createElement("input");
        input.type = "file";
        input.accept = accept;
        input.multiple = many;
        input.hidden = true;
        input.oncancel = () => input.remove();
        input.onchange = () => { input.remove(); for (const file of input.files) onFile(file); onEnd(); };
        document.body.append(input);
        input.click();
    }""",
)

internal fun listenForPhotos(onFile: (Blob) -> Unit, onEnd: () -> Unit): Unit = js(
    """{
        const take = (files) => {
            const photos = [...files].filter((file) => file.type.startsWith("image/"));
            photos.forEach((photo) => onFile(photo));
            if (photos.length) onEnd();
            return photos.length > 0;
        };
        addEventListener("dragover", (event) => event.preventDefault());
        addEventListener("drop", (event) => { event.preventDefault(); take(event.dataTransfer.files); });
        addEventListener("paste", (event) => { if (event.clipboardData && take(event.clipboardData.files)) event.preventDefault(); }, true);
    }""",
)

internal fun photoOf(blob: Blob) = PickedPhoto { Buffer().write(blob.readNow() ?: throw IOException("Unreadable")) }

@Composable
actual fun rememberPhotoPicker(onPicked: (List<PickedPhoto>) -> Unit): (() -> Unit)? {
    val callback by rememberUpdatedState(onPicked)
    return remember {
        {
            val photos = ArrayList<PickedPhoto>()
            choose(PHOTOS, many = true, onFile = { photos += photoOf(it) }, onEnd = { if (photos.isNotEmpty()) callback(photos) })
        }
    }
}

@Composable
actual fun rememberCollectionPicker(onPicked: (PickedFile) -> Unit): () -> Unit {
    val callback by rememberUpdatedState(onPicked)
    return remember {
        { choose("", many = false, onFile = { file -> callback(PickedFile { Buffer().write(file.readNow() ?: throw IOException("Unreadable")) }) }, onEnd = {}) }
    }
}

@Composable
actual fun rememberCamera(onCaptured: (PickedPhoto) -> Unit): (() -> Unit)? = null
