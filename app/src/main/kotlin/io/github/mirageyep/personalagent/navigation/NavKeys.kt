package io.github.mirageyep.personalagent.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Top-level tabs, in bottom-bar order. */
@Serializable
data object TodayKey : NavKey

@Serializable
data object ThreadsKey : NavKey

@Serializable
data object MemoryKey : NavKey

/** Pushed screens. */
@Serializable
data object SettingsKey : NavKey

/** Debug-only design-system gallery. */
@Serializable
data object GalleryKey : NavKey

val TopLevelKeys: List<NavKey> = listOf(TodayKey, ThreadsKey, MemoryKey)
