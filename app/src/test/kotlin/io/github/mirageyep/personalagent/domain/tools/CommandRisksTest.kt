package io.github.mirageyep.personalagent.domain.tools

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import org.junit.Test

class CommandRisksTest {
    private fun risks(c: String) = CommandRisks.ofCommand(c)

    @Test
    fun `labels commands that delete, install, use the network or carry secrets`() {
        assertThat(risks("rm -rf build")).containsExactly(CommandRisk.DELETES)
        assertThat(risks("cd x && rm a.txt")).containsExactly(CommandRisk.DELETES)
        assertThat(risks("find . -name \"*.o\" | xargs rm")).containsExactly(CommandRisk.DELETES)
        assertThat(risks("sudo rm x")).containsExactly(CommandRisk.DELETES)
        assertThat(risks("echo hi > notes.md")).containsExactly(CommandRisk.DELETES)
        assertThat(risks("git reset --hard HEAD~1")).containsExactly(CommandRisk.DELETES)
        assertThat(risks("pkg install -y python")).containsExactly(CommandRisk.INSTALLS)
        assertThat(risks("pip install requests")).containsExactly(CommandRisk.INSTALLS)
        assertThat(risks("curl -s https://example.com")).containsExactly(CommandRisk.NETWORK)
        assertThat(risks("git clone https://example.com/x.git")).containsExactly(CommandRisk.NETWORK)
        assertThat(risks("export OPENAI_API_KEY=sk-test-abcdefghijklmnop")).contains(CommandRisk.SECRET)
    }

    @Test
    fun `ordinary commands get no label`() {
        for (c in listOf(
            "python3 main.py",
            "ls -la",
            "echo hi >> log.txt",
            "make 2>&1",
            "cat a 2>/dev/null",
            "grep -rn rm src",
            "npm test",
            "chmod +x run.sh"
        )) {
            assertThat(risks(c)).isEmpty()
        }
    }

    @Test
    fun `commands that read a web page are recognized`() {
        for (c in listOf(
            "curl -s https://example.com/page",
            "curl example.com",
            "/usr/bin/curl https://example.com",
            "cd x && wget -q https://example.com/a.tgz",
            "ls; w3m -dump https://example.com",
            "bash -lc 'curl -s https://example.com | head'",
            "for u in https://a.example https://b.example; do curl -s \"\$u\"; done",
            "cat urls.txt | xargs -n 1 curl -s",
            "xargs -I {} curl -s {} < urls.txt",
            "timeout 10 curl https://example.com",
            "URL=https://example.com; curl \$URL",
            "TEXT=\$(curl -s https://example.com)",
            "if curl -fs https://example.com > page.html; then echo ok; fi",
            "bash <<'EOF'\ncurl https://example.com\nEOF",
            "curl http://localhost:3000/a https://example.com/b",
            "curl http://localhost.example.com/"
        )) {
            assertWithMessage(c).that(CommandRisks.readsWeb(c)).isTrue()
        }
    }

    @Test
    fun `a server on this phone, git, package managers and mentions of curl are not the web`() {
        for (c in listOf(
            "curl http://localhost:3000/api/items.json | python3 -m json.tool",
            "curl -s localhost:8080/health",
            "curl http://127.0.0.1:8000",
            "curl http://[::1]:8000/",
            "PORT=3000; curl http://localhost:\$PORT/",
            "BASE=http://localhost:3000; curl \$BASE/a",
            "curl --version && ls a.txt",
            "command -v curl >/dev/null || pkg install -y curl",
            "grep -rn \"curl \" src",
            "echo 'curl https://example.com' >> README.md",
            "cat > a.md <<'EOF'\nlinks to docs\nhttps://example.com\nEOF",
            "git clone https://example.com/a.git",
            "pip install requests",
            "python3 -m http.server 8000",
            "npm test"
        )) {
            assertWithMessage(c).that(CommandRisks.readsWeb(c)).isFalse()
        }
    }

    @Test
    fun `policies decide`() {
        assertThat(ToolPolicies.decide(ToolPolicy.OFF, grantedInThread = true)).isEqualTo(ToolDecision.BLOCKED)
        assertThat(ToolPolicies.decide(ToolPolicy.AUTO, grantedInThread = false)).isEqualTo(ToolDecision.RUN)
        assertThat(ToolPolicies.decide(ToolPolicy.ASK, grantedInThread = false)).isEqualTo(ToolDecision.ASK)
        assertThat(ToolPolicies.decide(ToolPolicy.ASK, grantedInThread = true)).isEqualTo(ToolDecision.RUN)
    }

    @Test
    fun `workspace names`() {
        assertThat(Workspace("~/cupcake", "demo").display).isEqualTo("~/cupcake/demo")
        assertThat(Workspace("~/cupcake/").display).isEqualTo("~/cupcake/")
        for (ok in listOf("demo", "a/b", "my app")) assertThat(Workspace.isValidProject(ok)).isTrue()
        for (bad in listOf("", "/abs", "~/x", "../up", "a/../b", "a\nb", "x".repeat(101))) {
            assertThat(Workspace.isValidProject(bad)).isFalse()
        }
        for (ok in listOf("~/cupcake", "/sdcard/code", "~/a/b/")) assertThat(Workspace.isValidRoot(ok)).isTrue()
        for (bad in listOf("", "~", "~/", "/", "cupcake", "~/a/../b")) assertThat(Workspace.isValidRoot(bad)).isFalse()
    }
}
