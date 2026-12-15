package io.github.mirageyep.personalagent.domain.tools

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.tools.shell.ShellEnvelope
import io.github.mirageyep.personalagent.domain.tools.shell.ShellScript
import org.junit.Test

class ShellEnvelopeTest {
    @Test
    fun `header values and base64 payloads`() {
        val e = ShellEnvelope.parse("CUPCAKE1 status=ok exit=3 timed_out=0\naGk=\n\n")!!
        assertThat(e.ok).isTrue()
        assertThat(e.int("exit")).isEqualTo(3)
        assertThat(e.text(0)).isEqualTo("hi")
        assertThat(e.text(1)).isEmpty()
        assertThat(e.payloads.map { it.size }).containsExactly(2, 0).inOrder()
        val err = ShellEnvelope.parse("CUPCAKE1 status=error code=changed\nbWFpbi5weQ==\n")!!
        assertThat(err.code to err.text(0)).isEqualTo("changed" to "main.py")
    }

    @Test
    fun `anything else is not an envelope`() {
        assertThat(ShellEnvelope.parse("")).isNull()
        assertThat(ShellEnvelope.parse("bash: line 1: syntax error")).isNull()
        assertThat(ShellEnvelope.parse("CUPCAKE1 exit=1")).isNull()
        assertThat(ShellEnvelope.parse("CUPCAKE1 status=ok\nnot base64!\n")).isNull()
    }

    @Test
    fun `the script ships as a resource`() {
        assertThat(ShellScript.text).contains("op_run")
    }
}
