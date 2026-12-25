package com.tamrakar.collector.segmentation

import android.content.Context

/** Licences of the native code inside MediaPipe; the build copies them out of the library. About 3 MB. */
fun magicTouchNotice(context: Context): String = context.assets.open("mediapipe-notice.txt").bufferedReader().use { it.readText() }
