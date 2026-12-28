package io.github.mirageyep.personalagent.core.security

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import com.google.crypto.tink.subtle.Hkdf
import io.github.mirageyep.personalagent.domain.backup.BackupCipher
import io.github.mirageyep.personalagent.domain.backup.BackupKey
import io.github.mirageyep.personalagent.domain.backup.CipherHeader
import io.github.mirageyep.personalagent.domain.backup.Passphrase
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PBKDF2 makes a key from the passphrase, HKDF makes the key of the file and the check value from that, and Tink's
 * streaming AES-GCM encrypts in segments that are checked one by one (PLAN §9.6.2).
 */
class TinkBackupCipher(private val iterations: Int = ITERATIONS) : BackupCipher {
    private val random = SecureRandom()

    override fun newKey(passphrase: Passphrase): BackupKey {
        val salt = ByteArray(CipherHeader.SALT_SIZE).also(random::nextBytes)
        val master = derive(passphrase, salt, iterations)
        return BackupKey(CipherHeader(iterations, salt, checkOf(master)).encode(), secretOf(master))
    }

    override fun keyFor(header: CipherHeader, passphrase: Passphrase): BackupKey? {
        val master = derive(passphrase, header.salt, header.iterations)
        if (!MessageDigest.isEqual(checkOf(master), header.check)) return null
        return BackupKey(header.encode(), secretOf(master))
    }

    override fun encrypt(out: OutputStream, key: BackupKey): OutputStream {
        out.write(key.header)
        return stream(key).newEncryptingStream(out, key.header)
    }

    override fun decrypt(input: InputStream, key: BackupKey): InputStream =
        stream(key).newDecryptingStream(input, key.header)

    private fun stream(key: BackupKey) = AesGcmHkdfStreaming(key.secret, HMAC, KEY_SIZE, SEGMENT_SIZE, 0)

    private fun secretOf(master: ByteArray) = Hkdf.computeHkdf(HMAC, master, ByteArray(0), FILE_INFO, KEY_SIZE)

    private fun checkOf(master: ByteArray) =
        Hkdf.computeHkdf(HMAC, master, ByteArray(0), CHECK_INFO, CipherHeader.CHECK_SIZE)

    internal fun derive(passphrase: Passphrase, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(passphrase.reveal().toCharArray(), salt, iterations, KEY_SIZE * 8)
        try {
            return SecretKeyFactory.getInstance("PBKDF2withHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        /** What OWASP recommends for PBKDF2 with SHA-256. It is in the header, so it can grow. */
        const val ITERATIONS = 600_000
        private const val HMAC = "HmacSha256"
        private const val KEY_SIZE = 32
        private const val SEGMENT_SIZE = 64 * 1024
        private val FILE_INFO = "cupcake backup file".toByteArray()
        private val CHECK_INFO = "cupcake backup check".toByteArray()
    }
}
