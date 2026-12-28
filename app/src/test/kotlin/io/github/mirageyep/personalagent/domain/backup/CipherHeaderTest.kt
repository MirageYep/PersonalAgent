package io.github.mirageyep.personalagent.domain.backup

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CipherHeaderTest {
    private val salt = ByteArray(16) { it.toByte() }
    private val check = ByteArray(16) { (it + 100).toByte() }
    private val bytes = CipherHeader(600_000, salt, check).encode()

    private fun errorOf(bytes: ByteArray) = (CipherHeader.decode(bytes) as CipherHeader.Decoded.Failed).error

    private fun changed(at: Int, vararg values: Int) =
        bytes.copyOf().also { values.forEachIndexed { i, v -> it[at + i] = v.toByte() } }

    @Test
    fun `its bytes are those of the plan, and come back`() {
        assertThat(bytes.joinToString("") { "%02x".format(it) }).isEqualTo(
            "43555043414b451a" + "01" + "01" + "000927c0" + "000102030405060708090a0b0c0d0e0f" +
                "6465666768696a6b6c6d6e6f70717273"
        )
        assertThat(bytes).hasLength(CipherHeader.SIZE)
        val header = (CipherHeader.decode(bytes) as CipherHeader.Decoded.Ok).header
        assertThat(header.iterations).isEqualTo(600_000)
        assertThat(header.salt).isEqualTo(salt)
        assertThat(header.check).isEqualTo(check)
    }

    @Test
    fun `a newer file is told from a damaged one`() {
        assertThat(errorOf(changed(8, 2))).isEqualTo(BackupError.NEWER_VERSION)
        assertThat(errorOf(changed(9, 2))).isEqualTo(BackupError.NEWER_VERSION)
        assertThat(errorOf(changed(8, 2).copyOf(20))).isEqualTo(BackupError.NEWER_VERSION)
        for (size in listOf(8, 9, 20, 45)) assertThat(errorOf(bytes.copyOf(size))).isEqualTo(BackupError.DAMAGED)
        // 0, 10,000,001 and a negative number of iterations.
        assertThat(errorOf(changed(10, 0, 0, 0, 0))).isEqualTo(BackupError.DAMAGED)
        assertThat(errorOf(changed(10, 0x00, 0x98, 0x96, 0x81))).isEqualTo(BackupError.DAMAGED)
        assertThat(errorOf(changed(10, 0xFF, 0, 0, 0))).isEqualTo(BackupError.DAMAGED)
        assertThat(CipherHeader.decode(changed(10, 0x00, 0x98, 0x96, 0x80)))
            .isInstanceOf(CipherHeader.Decoded.Ok::class.java)
    }
}
