package np.com.manjultamrakar.collector.links

import okio.ByteString
import okio.ByteString.Companion.decodeBase64

class LinkAddress(val id: String, val secret: ByteString) {
    fun on(server: String) = "$server/c/$id#$VERSION.${secret.base64Url().trimEnd('=')}"

    companion object {
        private const val VERSION = "1"

        fun parse(text: String, server: String): LinkAddress? {
            val (id, key) = partsOf(text, server, VERSION) ?: return null
            return key.decodeBase64()?.takeIf { it.size == SECRET }?.let { LinkAddress(id, it) }
        }

        fun serverOf(setting: String?): String? = setting?.trim()?.trimEnd('/')?.takeIf { server ->
            server.startsWith("https://") || Regex("http://(localhost|127\\.0\\.0\\.1)(:\\d+)?").matches(server)
        }
    }
}

private val Id = Regex("[A-Za-z0-9_-]{43}")

internal fun partsOf(text: String, server: String, version: String): Pair<String, String>? {
    val start = "$server/c/"
    val link = text.split(Regex("\\s+")).firstOrNull { it.startsWith(start, ignoreCase = true) } ?: return null
    val id = link.drop(start.length).substringBefore('#').trimEnd('/')
    val key = link.substringAfter('#', "").removePrefix("$version.")
    return (id to key).takeIf { Id.matches(id) && Id.matches(key) && link.contains("#$version.") }
}
