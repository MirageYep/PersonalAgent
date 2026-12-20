package io.github.mirageyep.personalagent.core.ui

import android.app.Activity
import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class AppVisibilityTest {
    @Test
    fun `visible while any screen is started, a rotation included`() {
        val visibility = AppVisibility()
        val first = Robolectric.buildActivity(Activity::class.java).setup().get()
        val second = Robolectric.buildActivity(Activity::class.java).setup().get()
        assertThat(visibility.visible.value).isFalse()
        visibility.onActivityStarted(first)
        visibility.onActivityStarted(second)
        visibility.onActivityStopped(first)
        assertThat(visibility.visible.value).isTrue()
        visibility.onActivityStopped(second)
        assertThat(visibility.visible.value).isFalse()
        // Extra stops never go below zero.
        visibility.onActivityStopped(second)
        visibility.onActivityStarted(first)
        assertThat(visibility.visible.value).isTrue()
    }
}
