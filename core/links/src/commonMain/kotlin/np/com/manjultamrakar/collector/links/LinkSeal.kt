package np.com.manjultamrakar.collector.links

import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString

internal const val CHUNK = 1024 * 1024
private const val NONCE = 12
private const val TAG = 16
internal const val SECRET = 32
internal const val SEAL = NONCE + TAG

internal class LinkSeal(id: String, secret: ByteString, private val name: String) {
    private val cipher = ChunkCipher(derive(id, secret, name).toByteArray())

    private fun label(item: String) = "$name/$item".encodeToByteArray()

    private fun label(position: Int, last: Boolean) = label("$position/${if (last) "last" else "more"}")

    fun seal(position: Int, last: Boolean, plain: ByteArray, nonce: ByteArray = secureBytes(NONCE)): ByteArray =
        seal(plain, label(position, last), nonce)

    fun open(position: Int, last: Boolean, sealed: ByteArray): ByteArray? =
        open(sealed, label(position, last))

    fun sealNamed(item: String, plain: ByteArray): ByteArray = seal(plain, label(item), secureBytes(NONCE))

    fun openNamed(item: String, sealed: ByteArray): ByteArray? = open(sealed, label(item))

    private fun seal(plain: ByteArray, label: ByteArray, nonce: ByteArray) = nonce + cipher.seal(nonce, plain, label)

    private fun open(sealed: ByteArray, label: ByteArray) =
        if (sealed.size <= SEAL) null else cipher.open(sealed.copyOf(NONCE), sealed.copyOfRange(NONCE, sealed.size), label)

    companion object {
        const val DOCUMENT = "document"
        fun derive(id: String, secret: ByteString, name: String): ByteString =
            Buffer().writeUtf8("collector/1/$name").writeByte(1).readByteString().hmacSha256(secret.hmacSha256(id.encodeUtf8()))

        fun newSecret(): ByteString = secureBytes(SECRET).toByteString()
    }
}
