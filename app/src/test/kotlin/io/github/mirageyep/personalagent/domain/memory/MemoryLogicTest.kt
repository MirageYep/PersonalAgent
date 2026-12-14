package io.github.mirageyep.personalagent.domain.memory

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.testing.testMemory
import org.junit.Test

class MemoryLogicTest {
    @Test
    fun `operations are read from prose, fences and bare lists`() {
        val add = """{"op":"ADD","type":"goal","content":"User trains for a half marathon","importance":4}"""
        val expected = listOf(MemoryOp.Add(MemoryType.GOAL, "User trains for a half marathon", 4))
        assertThat(MemoryOpsParser.parse("""{"operations":[$add]}""")).isEqualTo(expected)
        assertThat(MemoryOpsParser.parse("Sure!\n```json\n{\"operations\": [$add]}\n```\nDone.")).isEqualTo(expected)
        assertThat(MemoryOpsParser.parse("[$add]")).isEqualTo(expected)
        assertThat(MemoryOpsParser.parse(add)).isEqualTo(expected)
        assertThat(MemoryOpsParser.parse("""{"operations":[]}""")).isEmpty()
        assertThat(MemoryOpsParser.parse("Nothing to remember.")).isNull()
        assertThat(MemoryOpsParser.parse("")).isNull()
    }

    @Test
    fun `broken operations are skipped and the rest is kept`() {
        val ops =
            MemoryOpsParser.parse(
                """{"operations":[
                    {"op":"ADD","type":"BANANA","content":" A ","importance":"9","sensitive":true},
                    {"op":"ADD","content":""}, {"op":"ADD"}, {"op":"EXPLODE","id":"1"}, 7, null,
                    {"op":"update","id":"k2","content":"B","evidence":"m1"}, {"op":"UPDATE","content":"no id"},
                    {"op":"DELETE","id":"k3"}, {"op":"DELETE"}, {"op":"NOOP"}]}"""
            )
        assertThat(ops)
            .containsExactly(
                MemoryOp.Add(MemoryType.FACT, "A", 5, sensitive = true),
                MemoryOp.Update("k2", "B", "m1"),
                MemoryOp.Delete("k3")
            ).inOrder()
        val cut = """{"operations":[{"op":"DELETE","id":"k1"},{"op":"DELETE","id":"k2"},{"op":"ADD","cont"""
        assertThat(MemoryOpsParser.parse(cut)).containsExactly(MemoryOp.Delete("k1"), MemoryOp.Delete("k2"))
        val many = List(30) { """{"op":"DELETE","id":"k$it"}""" }.joinToString(",", "[", "]")
        assertThat(MemoryOpsParser.parse(many)).hasSize(MemoryOpsParser.MAX_OPS)
    }

    @Test
    fun `statements are one line of limited length`() {
        assertThat(MemoryText.clean("  a\n\n b  ")).isEqualTo("a b")
        val long = MemoryText.clean("word ".repeat(100))
        assertThat(long.length).isAtMost(Memory.MAX_LENGTH)
        assertThat(long).endsWith("word…")
        assertThat(MemoryText.clean("长".repeat(300))).hasLength(Memory.MAX_LENGTH)
        assertThat(MemoryText.key("User likes tea.")).isEqualTo(MemoryText.key("user likes  TEA"))
    }

    @Test
    fun `secrets are recognized`() {
        // Split so that secret scanners do not mistake these made-up values for real ones.
        listOf(
            "Key is sk-test-1234567890abcdef",
            "ghp_" + "abcdefghijklmnopqrstuvwxyz0123",
            "AKIA" + "ABCDEFGHIJKLMNOP",
            "AIza" + "SyA1234567890abcdefghijklmnopqrstu",
            "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abc",
            "token 9f86d081884c7d659a2feaa0c55ad015a3bf4f1b",
            "Card 4111 1111 1111 1111",
            "Card 5500-0000-0000-0004.",
            "IBAN DE89 3704 0044 0532 0130 00",
            "User's IBAN is GB82WEST12345698765432",
            "The wifi password is hunter2",
            "Password: hunter2",
            "PIN for the bank card is 4821",
            "密码是 abc123",
            "-----BEGIN " + "PRIVATE KEY-----\nabc\n-----END " + "PRIVATE KEY-----"
        ).forEach { assertThat(it to SensitiveContentFilter.isSensitive(it)).isEqualTo(it to true) }
    }

    @Test
    fun `ordinary statements are left alone`() {
        listOf(
            "User's phone number is +49 170 1234567",
            "User was born on 1990-04-12 and moved in 2015",
            "Order 4111 1111 1111 1112 arrived", // fails the card checksum
            "User runs 12.5 km every Sunday at 07:30",
            "User forgets passwords often and wants a password manager",
            "User likes to pin recipes on the board",
            "User's sister Mia lives in Lyon",
            "DE89 3704 0044 0532 0130 01", // wrong check digits
            "用户喜欢长跑",
            "See https://example.com/articles/how-to-run-a-half-marathon-in-twelve-weeks"
        ).forEach { assertThat(it to SensitiveContentFilter.redact(it)).isEqualTo(it to it) }
    }

    @Test
    fun `redaction keeps the rest of the text`() {
        assertThat(SensitiveContentFilter.redact("Pay with 4111111111111111 on Friday"))
            .isEqualTo("Pay with [removed] on Friday")
        assertThat(SensitiveContentFilter.redact("DE89370400440532013000 BANK transfer"))
            .isEqualTo("[removed] BANK transfer")
    }

    @Test
    fun `words are compared without endings, case and filler`() {
        assertThat(MemoryTokenizer.tokens("The user's Runs, in 2026!")).containsExactly("run", "2026")
        assertThat(MemoryTokenizer.tokens("我喜欢跑步 ok")).containsExactly("我喜", "喜欢", "欢跑", "跑步", "ok")
        assertThat(MemoryTokenizer.tokens("茶")).containsExactly("茶")
        assertThat(MemoryTokenizer.tokens(" … ")).isEmpty()
    }

    @Test
    fun `relevant, important and recent memories come first, in a stable order`() {
        val day = 86_400_000L
        val run = testMemory("run", "User runs every Sunday")
        val sister = testMemory("sister", "User's sister Mia lives in Lyon")
        val cjk = testMemory("cjk", "用户喜欢在早上跑步")
        val all = listOf(sister, cjk, run)

        fun top(query: String, list: List<Memory> = all) = MemoryRanker.ranked(list, query, 100 * day).first().id
        assertThat(top("Plan my Sunday run")).isEqualTo("run")
        assertThat(top("What should I bring Mia?")).isEqualTo("sister")
        assertThat(top("跑步计划")).isEqualTo("cjk")
        assertThat(top("x", listOf(run, sister.copy(importance = 5)))).isEqualTo("sister")
        assertThat(top("x", listOf(run, sister.copy(updatedAt = 99 * day)))).isEqualTo("sister")
        assertThat(top("x", listOf(run, sister.copy(useCount = 10)))).isEqualTo("sister")
        val order = MemoryRanker.ranked(all, "", 0).map { it.id }
        assertThat(order).isEqualTo(listOf("cjk", "run", "sister"))
        assertThat(MemoryRanker.ranked(all.reversed(), "", 0).map { it.id }).isEqualTo(order)
    }

    @Test
    fun `the budget limits everything except pinned items and rules`() {
        val rule = testMemory("rule", "Answer in short sentences", MemoryType.INSTRUCTION, importance = 1)
        val pinned = testMemory("pinned", "User is called Alex", pinned = true)
        val facts = List(20) { testMemory("f$it", "User likes thing number $it very much") }
        val cost = MemoryRanker.tokens(facts[0])
        val picked =
            MemoryRanker.select(facts + rule + pinned, "thing", 0, budgetTokens = cost * 5 + MemoryRanker.tokens(rule))
        assertThat(picked.map { it.id }.take(2)).containsExactly("pinned", "rule")
        assertThat(picked.size).isIn(5..7)
        assertThat(MemoryRanker.select(facts + rule + pinned, "thing", 0, 0).map { it.id })
            .containsExactly("pinned", "rule")
        assertThat(MemoryRanker.select(facts, "unrelated words", 0, 800, onlyRelevant = true)).isEmpty()
    }
}
