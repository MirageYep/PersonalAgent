package io.github.mirageyep.personalagent.domain.backup

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PassphraseTest {
    @Test
    fun `different keyboards give the same passphrase`() {
        // The space of a Chinese keyboard, a no-break space, and é as one character or two.
        assertThat(Passphrase.of("四个\u3000随机\u00A0的词").reveal()).isEqualTo("四个 随机 的词")
        assertThat(Passphrase.of("cafe\u0301").reveal()).isEqualTo(Passphrase.of("caf\u00E9").reveal())
        assertThat(Passphrase.of("  two words\u3000").reveal()).isEqualTo("two words")
        // Fullwidth letters are other letters.
        assertThat(Passphrase.of("Ａ").reveal()).isEqualTo("Ａ")
    }

    @Test
    fun `its length counts what people count, and it is never printed`() {
        assertThat(Passphrase.of("12345678901").length).isLessThan(Passphrase.MIN_CHARS)
        assertThat(Passphrase.of("🧁".repeat(12)).length).isEqualTo(Passphrase.MIN_CHARS)
        assertThat(Passphrase.of("secret words").toString()).isEqualTo("Passphrase(…)")
    }
}
