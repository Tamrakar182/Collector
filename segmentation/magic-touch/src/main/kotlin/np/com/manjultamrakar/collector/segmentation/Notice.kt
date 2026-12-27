package np.com.manjultamrakar.collector.segmentation

import android.content.Context

fun magicTouchNotice(context: Context): String = context.assets.open("mediapipe-notice.txt").bufferedReader().use { it.readText() }
