package io.github.mirageyep.personalagent.core.security

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.backup.CipherHeader
import io.github.mirageyep.personalagent.domain.backup.Passphrase
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.assertThrows
import org.junit.Test

class TinkBackupCipherTest {
    private val cipher = TinkBackupCipher(iterations = 1_000)
    private val passphrase = Passphrase.of("four random words here")

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun `the key derivation is the public one`() {
        // RFC 7914, section 11.
        assertThat(hex(cipher.derive(Passphrase.of("passwd"), "salt".toByteArray(), 1)))
            .isEqualTo("55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc")
        assertThat(hex(cipher.derive(Passphrase.of("Password"), "NaCl".toByteArray(), 80_000)))
            .isEqualTo("4ddcd8f60b98be21830cee5ef22701f9641a4418d04c0414aeff08876b34ab56")
        // From Python's hashlib.pbkdf2_hmac.
        assertThat(hex(cipher.derive(Passphrase.of("四个 随机 的词 Ünï"), ByteArray(16) { it.toByte() }, 1_000)))
            .isEqualTo("80b6fad598375d28c829bacd674e37597867cd80f7d9493873c76f81e1ed14a5")
    }

    private fun encrypted(plain: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        cipher.encrypt(out, cipher.newKey(passphrase)).use { it.write(plain) }
        return out.toByteArray()
    }

    private fun headerOf(file: ByteArray) =
        (CipherHeader.decode(file.copyOf(CipherHeader.SIZE)) as CipherHeader.Decoded.Ok).header

    private fun decrypted(file: ByteArray): ByteArray {
        val key = cipher.keyFor(headerOf(file), passphrase)!!
        val body = ByteArrayInputStream(file, CipherHeader.SIZE, file.size - CipherHeader.SIZE)
        return cipher.decrypt(body, key).use { it.readBytes() }
    }

    @Test
    fun `what goes in comes out, also at the borders of the segments`() {
        for (size in listOf(0, 1, 65_455, 65_456, 65_457, 65_536, 200_000)) {
            val plain = ByteArray(size) { (it % 251).toByte() }
            assertThat(decrypted(encrypted(plain))).isEqualTo(plain)
        }
    }

    @Test
    fun `each file has a key of its own, and only the passphrase makes it again`() {
        val file = encrypted("chat".toByteArray())
        assertThat(headerOf(file).salt).isNotEqualTo(headerOf(encrypted("chat".toByteArray())).salt)
        assertThat(cipher.keyFor(headerOf(file), Passphrase.of("four random words her"))).isNull()
        assertThat(cipher.keyFor(headerOf(file), passphrase)).isNotNull()
    }

    @Test
    fun `a changed, shortened or longer file fails`() {
        val file = encrypted(ByteArray(150_000) { (it % 251).toByte() })
        val header = headerOf(file)
        val key = cipher.keyFor(header, passphrase)!!

        fun read(bytes: ByteArray) =
            cipher.decrypt(ByteArrayInputStream(bytes, CipherHeader.SIZE, bytes.size - CipherHeader.SIZE), key)
                .use { it.readBytes() }
        for (at in listOf(46, 50, 90, 1_000, 65_581, 65_582, 65_583, 131_118, file.size - 1)) {
            val changed = file.copyOf().also { it[at] = (it[at] + 1).toByte() }
            assertThrows("byte $at", IOException::class.java) { read(changed) }
        }
        // The ends of the first two segments are at 46 + 65,536 and 46 + 131,072.
        for (size in listOf(46, 60, 1_000, 65_582, 131_118, file.size - 1)) {
            assertThrows("$size bytes", IOException::class.java) { read(file.copyOf(size)) }
        }
        assertThrows(IOException::class.java) { read(file + 0) }

        // The header is checked with every segment, so nobody can swap it.
        val other = CipherHeader(header.iterations, ByteArray(16), header.check).encode()
        val swapped = io.github.mirageyep.personalagent.domain.backup.BackupKey(other, key.secret)
        assertThrows(IOException::class.java) {
            cipher.decrypt(ByteArrayInputStream(file, 46, file.size - 46), swapped).use { it.readBytes() }
        }
    }

    @Test
    fun `the app uses the number that OWASP recommends`() {
        val key = TinkBackupCipher().newKey(passphrase)
        assertThat((CipherHeader.decode(key.header) as CipherHeader.Decoded.Ok).header.iterations).isEqualTo(600_000)
    }
}
