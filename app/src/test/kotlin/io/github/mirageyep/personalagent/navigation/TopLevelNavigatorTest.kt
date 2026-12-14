package io.github.mirageyep.personalagent.navigation

import androidx.navigation3.runtime.NavKey
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class TopLevelNavigatorTest {
    private val stack = mutableListOf<NavKey>(TodayKey)
    private val nav = TopLevelNavigator(stack)

    @Test
    fun `starts on Today at top level`() {
        assertThat(stack).containsExactly(TodayKey)
        assertThat(nav.currentTab).isEqualTo(TodayKey)
        assertThat(nav.screens).containsExactly(TabsKey)
    }

    @Test
    fun `empty stack is seeded with Today`() {
        val empty = mutableListOf<NavKey>()
        TopLevelNavigator(empty)
        assertThat(empty).containsExactly(TodayKey)
    }

    @Test
    fun `selecting tabs keeps Today at the root`() {
        nav.selectTab(ThreadsKey)
        assertThat(stack).containsExactly(TodayKey, ThreadsKey).inOrder()
        nav.selectTab(MemoryKey)
        assertThat(stack).containsExactly(TodayKey, MemoryKey).inOrder()
        assertThat(nav.currentTab).isEqualTo(MemoryKey)
        nav.selectTab(TodayKey)
        assertThat(stack).containsExactly(TodayKey)
    }

    @Test
    fun `back goes to Today, then signals exit`() {
        nav.selectTab(ThreadsKey)
        assertThat(nav.back()).isTrue()
        assertThat(stack).containsExactly(TodayKey)
        assertThat(nav.back()).isFalse()
        assertThat(stack).containsExactly(TodayKey)
    }

    @Test
    fun `pushed screens cover the tabs and keep the tab`() {
        nav.selectTab(ThreadsKey)
        // Changing the tab changes nothing about the screens, so only the pages move.
        assertThat(nav.screens).containsExactly(TabsKey)
        nav.navigate(SettingsKey)
        assertThat(nav.screens).containsExactly(TabsKey, SettingsKey).inOrder()
        assertThat(nav.currentTab).isEqualTo(ThreadsKey)
        nav.navigate(GalleryKey)
        assertThat(stack).containsExactly(TodayKey, ThreadsKey, SettingsKey, GalleryKey).inOrder()
        nav.back()
        nav.back()
        assertThat(nav.screens).containsExactly(TabsKey)
        assertThat(nav.currentTab).isEqualTo(ThreadsKey)
    }

    @Test
    fun `reselecting a tab pops back to its root`() {
        nav.selectTab(MemoryKey)
        nav.navigate(SettingsKey)
        nav.selectTab(MemoryKey)
        assertThat(stack).containsExactly(TodayKey, MemoryKey).inOrder()
    }

    @Test
    fun `navigate to a tab key behaves like selecting it`() {
        nav.navigate(SettingsKey)
        nav.navigate(ThreadsKey)
        assertThat(stack).containsExactly(TodayKey, ThreadsKey).inOrder()
    }

    @Test
    fun `selectTab rejects non-tab keys`() {
        assertThrows(IllegalArgumentException::class.java) { nav.selectTab(SettingsKey) }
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
    fun `popToOrReplace without the target replaces the current screen, never a tab`() {
        nav.navigate(ImportKey("{}"))
        nav.popToOrReplace(ProvidersKey)
        assertThat(stack).containsExactly(TodayKey, ProvidersKey).inOrder()
        nav.selectTab(MemoryKey)
        nav.replace(ProvidersKey)
        assertThat(stack).containsExactly(TodayKey, MemoryKey, ProvidersKey).inOrder()
    }
}
