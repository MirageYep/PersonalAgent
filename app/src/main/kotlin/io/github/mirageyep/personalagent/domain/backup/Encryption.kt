package io.github.mirageyep.personalagent.domain.backup

import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.text.Normalizer

/**
 * What the user typed, in the one form that makes the key (RFC 8265): a Chinese keyboard types another space than an
 * English one, and an accent can be one character or two. It is stored nowhere, and [toString] does not show it.
 */
class Passphrase private constructor(private val value: String) {
    fun reveal(): String = value

    /** Counted as people do, so an emoji is one. */
    val length: Int get() = value.codePointCount(0, value.length)

    override fun toString() = "Passphrase(…)"

    companion object {
        /** Only for new files. */
        const val MIN_CHARS = 12

        fun of(typed: String): Passphrase {
            val spaces =
                typed.map { if (Character.getType(it) == Character.SPACE_SEPARATOR.toInt()) ' ' else it }
                    .joinToString("")
            return Passphrase(Normalizer.normalize(spaces, Normalizer.Form.NFC).trim(' '))
        }
    }
}

/**
 * The start of an encrypted backup (PLAN §9.6.2): how the key was made from the passphrase. Nothing in it is secret.
 * [check] tells a wrong passphrase from a damaged file.
 */
class CipherHeader(val iterations: Int, val salt: ByteArray, val check: ByteArray) {
    init {
        require(salt.size == SALT_SIZE && check.size == CHECK_SIZE)
    }

    fun encode(): ByteArray = ByteBuffer.allocate(SIZE)
        .put(MAGIC).put(CONTAINER_VERSION).put(PBKDF2_SHA256).putInt(iterations).put(salt).put(check)
        .array()

    sealed interface Decoded {
        data class Ok(val header: CipherHeader) : Decoded

        data class Failed(val error: BackupError) : Decoded
    }

    companion object {
        /** "CUPCAKE" and an end-of-text mark. */
        val MAGIC: ByteArray = "CUPCAKE".toByteArray() + 0x1A
        const val SALT_SIZE = 16
        const val CHECK_SIZE = 16
        const val SIZE = 46
        private const val CONTAINER_VERSION: Byte = 1
        private const val PBKDF2_SHA256: Byte = 1

        /** No file can keep the phone busy for minutes. */
        const val MAX_ITERATIONS = 10_000_000

        /** [bytes] start with [MAGIC]; there may be fewer than [SIZE]. */
        fun decode(bytes: ByteArray): Decoded {
            // A newer version may be longer or shorter, so this comes first.
            if (bytes.size > MAGIC.size + 1 &&
                (bytes[MAGIC.size] != CONTAINER_VERSION || bytes[MAGIC.size + 1] != PBKDF2_SHA256)
            ) {
                return Decoded.Failed(BackupError.NEWER_VERSION)
            }
            if (bytes.size < SIZE) return Decoded.Failed(BackupError.DAMAGED)
            val rest = ByteBuffer.wrap(bytes).position(MAGIC.size + 2) as ByteBuffer
            val iterations = rest.getInt()
            if (iterations !in 1..MAX_ITERATIONS) return Decoded.Failed(BackupError.DAMAGED)
            val salt = ByteArray(SALT_SIZE).also { rest.get(it) }
            return Decoded.Ok(CipherHeader(iterations, salt, ByteArray(CHECK_SIZE).also { rest.get(it) }))
        }
    }
}

/** The key of one file, with the header that belongs to it. Not a data class, so nothing prints it. */
class BackupKey(internal val header: ByteArray, internal val secret: ByteArray)

interface BackupCipher {
    /** Takes seconds, on purpose: whoever has the file can try passphrases as fast as this goes. */
    fun newKey(passphrase: Passphrase): BackupKey

    /** As slow as [newKey]. Null when the passphrase is wrong. */
    fun keyFor(header: CipherHeader, passphrase: Passphrase): BackupKey?

    /** Writes the header. Only closing the result makes the file whole. */
    fun encrypt(out: OutputStream, key: BackupKey): OutputStream

    /** [input] stands behind the header. A changed or cut-off file is an IOException, at the latest at its end. */
    fun decrypt(input: InputStream, key: BackupKey): InputStream
}
