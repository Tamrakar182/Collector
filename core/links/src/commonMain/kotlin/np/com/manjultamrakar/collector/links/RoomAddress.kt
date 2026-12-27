package np.com.manjultamrakar.collector.links

import okio.ByteString
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.encodeUtf8

class RoomAddress private constructor(val id: String, val secret: ByteString, val canEdit: Boolean) {
    internal val copySecret = if (canEdit) derive(secret, "view") else secret

    internal val token: String? = if (canEdit) tokenOf(secret) else null

    fun on(server: String) = if (canEdit) "$server/c/$id#$VERSION.${secret.base64Url().trimEnd('=')}" else LinkAddress(id, secret).on(server)

    fun forWatching() = RoomAddress(id, copySecret, canEdit = false)

    companion object {
        private const val VERSION = "2"
        private const val PURPOSE = "room"

        fun forEditing(id: String, secret: ByteString) = RoomAddress(id, secret, canEdit = true)

        fun forWatching(link: LinkAddress) = RoomAddress(link.id, link.secret, canEdit = false)

        fun parse(text: String, server: String): RoomAddress? {
            val (id, key) = partsOf(text, server, VERSION) ?: return null
            return key.decodeBase64()?.takeIf { it.size == SECRET }?.let { forEditing(id, it) }
        }

        internal fun tokenOf(secret: ByteString) = derive(secret, "edit").hex()

        internal fun editorsOf(secret: ByteString) = tokenOf(secret).encodeUtf8().sha256().hex()

        internal fun copySecretOf(secret: ByteString) = derive(secret, "view")

        private fun derive(secret: ByteString, name: String) = LinkSeal.derive(PURPOSE, secret, name)
    }
}
