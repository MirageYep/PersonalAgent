package io.github.mirageyep.personalagent.core.ui

import android.app.Activity
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class AppVisibilityTest {
    @Test
    fun `visible while any screen is started`() {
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

    @Test
    fun `leaving is noticed after any number of rotations`() {
        for (rotations in listOf(0, 1, 3)) {
            val visibility = AppVisibility()
            val app = ApplicationProvider.getApplicationContext<Application>()
            visibility.register(app)
            val seen = mutableListOf<Boolean>()
            val scope = CoroutineScope(Dispatchers.Unconfined)
            scope.launch { visibility.visible.collect { seen += it } }
            val screen = Robolectric.buildActivity(Activity::class.java).setup()
            repeat(rotations) { screen.recreate() }
            // A rotation is not leaving, not even for a moment.
            assertThat(seen).containsExactly(false, true).inOrder()
            screen.pause().stop()
            assertThat(visibility.visible.value).isFalse()
            screen.restart().start().resume()
            assertThat(visibility.visible.value).isTrue()
            scope.cancel()
            app.unregisterActivityLifecycleCallbacks(visibility)
        }
    }
}
