package np.com.manjultamrakar.collector.portable

import okio.Deflater
import okio.DeflaterSink
import okio.Inflater
import okio.InflaterSource
import okio.Sink
import okio.Source

internal actual fun deflating(sink: Sink, level: Int): Sink = DeflaterSink(sink, Deflater(level, true))

internal actual fun inflating(source: Source): Source = InflaterSource(source, Inflater(true))
