package io.github.mirageyep.personalagent.navigation

import androidx.navigation3.runtime.NavKey
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TopLevelNavigatorTest {
    private val stack = mutableListOf<NavKey>(TodayKey)
    private val nav = TopLevelNavigator(stack)

    @Test
    fun `starts on Home`() {
        assertThat(stack).containsExactly(TodayKey)
        assertThat(nav.screens).containsExactly(HomeKey)
    }

    @Test
    fun `empty stack is seeded with Today`() {
        val empty = mutableListOf<NavKey>()
        TopLevelNavigator(empty)
        assertThat(empty).containsExactly(TodayKey)
    }

    @Test
    fun `pushed screens cover Home, and Back pops them, then signals exit`() {
        nav.navigate(MemoryKey)
        assertThat(nav.screens).containsExactly(HomeKey, MemoryKey).inOrder()
        nav.navigate(ChatKey("c1"))
        assertThat(stack).containsExactly(TodayKey, MemoryKey, ChatKey("c1")).inOrder()
        assertThat(nav.back()).isTrue()
        assertThat(nav.back()).isTrue()
        assertThat(nav.screens).containsExactly(HomeKey)
        assertThat(nav.back()).isFalse()
        assertThat(stack).containsExactly(TodayKey)
    }

    @Test
    fun `home and navigating to Today pop everything`() {
        nav.navigate(SettingsKey)
        nav.navigate(GalleryKey)
        nav.home()
        assertThat(stack).containsExactly(TodayKey)
        nav.navigate(SettingsKey)
        nav.navigate(TodayKey)
        assertThat(stack).containsExactly(TodayKey)
    }

    @Test
    fun `replace swaps the pushed screen, popToOrReplace returns to an earlier one`() {
        nav.navigate(SettingsKey)
        nav.navigate(ProvidersKey)
        nav.navigate(ProviderEditorKey(presetId = "anthropic"))
        nav.replace(ModelsKey("p1"))
        assertThat(stack).containsExactly(TodayKey, SettingsKey, ProvidersKey, ModelsKey("p1")).inOrder()
        nav.navigate(ImportKey("{}"))
        nav.popToOrReplace(ProvidersKey)
        assertThat(stack).containsExactly(TodayKey, SettingsKey, ProvidersKey).inOrder()
    }

    @Test
    fun `popToOrReplace without the target replaces the current screen, never Home`() {
        nav.navigate(ImportKey("{}"))
        nav.popToOrReplace(ProvidersKey)
        assertThat(stack).containsExactly(TodayKey, ProvidersKey).inOrder()
        nav.home()
        nav.replace(ProvidersKey)
        assertThat(stack).containsExactly(TodayKey, ProvidersKey).inOrder()
    }

    @Test
    fun `an open chat comes back as it was, another one opens over Home`() {
        nav.navigate(ChatKey("c1", "m"))
        nav.navigate(MemoryKey)
        nav.showChat("c1")
        assertThat(stack).containsExactly(TodayKey, ChatKey("c1", "m")).inOrder()
        nav.showChat("c2")
        assertThat(stack).containsExactly(TodayKey, ChatKey("c2")).inOrder()
    }

    @Test
    fun `opening from a list replaces what lies above it`() {
        nav.openFrom(SettingsKey, UsageKey)
        // No such list: like navigate.
        assertThat(stack).containsExactly(TodayKey, UsageKey).inOrder()
        nav.home()
        nav.navigate(SettingsKey)
        nav.openFrom(SettingsKey, UsageKey)
        nav.navigate(PricesKey)
        nav.openFrom(SettingsKey, DataKey)
        assertThat(stack).containsExactly(TodayKey, SettingsKey, DataKey).inOrder()
        nav.openFrom(SettingsKey, DataKey)
        assertThat(stack).containsExactly(TodayKey, SettingsKey, DataKey).inOrder()
        nav.openFrom(TodayKey, ChatKey("a"))
        nav.openFrom(TodayKey, ChatKey("a", "m"))
        assertThat(stack).containsExactly(TodayKey, ChatKey("a", "m")).inOrder()
    }

    @Test
    fun `leaving a page closes everything above it`() {
        nav.navigate(SettingsKey)
        nav.navigate(UsageKey)
        nav.navigate(PricesKey)
        nav.leave(MemoryKey)
        assertThat(stack).hasSize(4)
        nav.leave(SettingsKey)
        assertThat(stack).containsExactly(TodayKey)
        nav.leave(TodayKey)
        assertThat(stack).containsExactly(TodayKey)
    }
}
