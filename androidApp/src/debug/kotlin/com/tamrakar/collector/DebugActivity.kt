package com.tamrakar.collector

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import com.tamrakar.collector.app.PickedPhoto
import com.tamrakar.collector.app.Screen
import com.tamrakar.collector.model.AddSource
import com.tamrakar.collector.model.CanvasElement
import com.tamrakar.collector.model.ElementTransform
import com.tamrakar.collector.storage.newId
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okio.Buffer
import okio.source
import java.io.File
import kotlin.random.Random

/**
 * Test hooks for the collection that is open, driven from adb. Debug builds only.
 *
 *     adb shell am start -n com.tamrakar.collector.debug/com.tamrakar.collector.DebugActivity --es do import
 *     ... --es do photos --ei n 1000      distinct generated photos, through the real importer
 *     ... --es do swatches --ei n 10000   elements of a type this app does not know
 *     ... --es do verify                  rebuilds from the log and compares with what is saved
 */
class DebugActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as CollectorApplication).graph
        val editor = (graph.state.screen as? Screen.Editor)?.editor
        val n = intent.getIntExtra("n", 100)
        if (editor == null) Log.w(TAG, "open a collection first") else when (intent.getStringExtra("do")) {
            "import" -> editor.importPhotos(File(cacheDir, "pics").listFiles().orEmpty().sorted().map { f -> PickedPhoto { f.source() } })
            "photos" -> editor.importPhotos(List(n) { i -> PickedPhoto { photo(i) } })
            "swatches" -> {
                val random = Random(1)
                val spread = 40.0 * kotlin.math.sqrt(n.toDouble())
                editor.add(
                    List(n) { i ->
                        CanvasElement(
                            newId(), "debug.swatch", 1,
                            ElementTransform(random.nextDouble(-spread, spread), random.nextDouble(-spread, spread), 60.0, 40.0, random.nextDouble(360.0)),
                            z = i.toDouble(), content = JsonObject(emptyMap()), createdAt = 0, modifiedAt = 0,
                        )
                    },
                    AddSource.CREATE,
                )
            }
            "verify" -> graph.scope.launch {
                val id = editor.document.id
                val line = withContext(graph.storage) {
                    val saved = graph.documents.open(id)!!.state
                    "log=${graph.documents.rebuild(id) == saved} fromStart=${graph.documents.rebuild(id, graph.documents.operationCount(id).toInt()) == saved} " +
                        "memory=${editor.document == saved} elements=${saved.elements.size} operations=${graph.documents.operationCount(id)}"
                }
                Log.i(TAG, line)
            }
        }
        finish()
    }

    private fun photo(i: Int): Buffer {
        val random = Random(i)
        val bitmap = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(Color.HSVToColor(floatArrayOf(random.nextFloat() * 360, .5f, .95f)))
        repeat(12) {
            paint.color = Color.HSVToColor(floatArrayOf(random.nextFloat() * 360, .7f, .8f))
            canvas.drawCircle(random.nextFloat() * 1200, random.nextFloat() * 900, 40 + random.nextFloat() * 220, paint)
        }
        return Buffer().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it.outputStream()); bitmap.recycle() }
    }

    private companion object { const val TAG = "CollectorDebug" }
}
