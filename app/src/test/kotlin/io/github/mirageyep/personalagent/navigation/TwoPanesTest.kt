package io.github.mirageyep.personalagent.navigation

import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/** The tables of PLAN §9.6.6, without drawing anything. */
class TwoPanesTest {
    private val slots = PaneSlots({}, {})
    private val chat = ChatKey("c")

    private fun entries(vararg above: NavKey) = (listOf(HomeKey) + above).map {
        NavEntry(it, contentKey = it.toString()) {}.withRole(it)
    }

    private fun scene(vararg above: NavKey) = TwoPanes(slots, wide = true).scene(entries(*above))

    /** Left, right, how many pages one Back closes, and whether the right side has an arrow. */
    private fun row(vararg above: NavKey) = scene(*above)?.let {
        val left = it.list?.contentKey ?: it.key
        listOf(left, it.page?.contentKey, above.size + 1 - it.previousEntries.size, it.arrow)
    }

    @Test
    fun `what stands where, where Back leads, and where the arrow shows`() {
        val rows =
            listOf(
                arrayOf<NavKey>() to listOf("chats", "HomeKey", 1, false),
                arrayOf<NavKey>(chat) to listOf("chats", "$chat", 1, false),
                arrayOf(chat, MemoryKey) to listOf("chats", "MemoryKey", 1, true),
                arrayOf(chat, ProvidersKey) to listOf("chats", "ProvidersKey", 1, true),
                arrayOf<NavKey>(MemoryKey) to listOf("chats", "MemoryKey", 1, true),
                arrayOf<NavKey>(SettingsKey) to listOf("SettingsKey", null, 1, false),
                // The list beside it is no step: Settings closes too.
                arrayOf<NavKey>(SettingsKey, UsageKey) to listOf("SettingsKey", "UsageKey", 2, false),
                arrayOf<NavKey>(SettingsKey, UsageKey, PricesKey) to listOf("SettingsKey", "PricesKey", 1, true),
                arrayOf<NavKey>(SettingsKey, ProvidersKey, ModelsKey("p")) to
                    listOf("SettingsKey", "${ModelsKey("p")}", 1, true),
                arrayOf(chat, SettingsKey) to listOf("SettingsKey", null, 1, false),
                arrayOf(MemoryKey, LifeMapKey, chat) to listOf("chats", "$chat", 1, true)
            )
        for ((above, expected) in rows) {
            assertWithMessage(above.joinToString()).that(row(*above)).isEqualTo(expected)
        }
    }

    @Test
    fun `what holds input takes the whole window, with everything opened from it`() {
        assertThat(scene(SettingsKey, ProvidersKey, ProviderEditorKey())).isNull()
        assertThat(scene(OnboardingKey, ProvidersKey)).isNull()
        assertThat(scene(MemoryKey, LifeMapKey)).isNull()
        assertThat(scene(ImportKey("i"))).isNull()
        assertThat(scene(SettingsKey, ProvidersKey)).isNotNull()
    }

    @Test
    fun `a narrow window has one page`() {
        assertThat(TwoPanes(slots, wide = false).scene(entries(SettingsKey, UsageKey))).isNull()
    }

    @Test
    fun `scenes are equal whatever stands in the slots`() {
        val entries = entries(SettingsKey, UsageKey)
        val one = TwoPanes(slots, true).scene(entries)
        val other = TwoPanes(PaneSlots({}, {}), true).scene(entries)
        assertThat(one).isEqualTo(other)
        assertThat(one.hashCode()).isEqualTo(other.hashCode())
        assertThat(one).isNotEqualTo(scene(SettingsKey, DataKey))
        // NavDisplay moves the whole window only when the key changes.
        assertThat(one?.key).isEqualTo(scene(SettingsKey, DataKey)?.key)
        assertThat(one?.key).isNotEqualTo(scene()?.key)
    }
}
