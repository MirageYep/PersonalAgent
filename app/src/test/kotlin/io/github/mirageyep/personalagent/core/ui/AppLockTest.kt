package io.github.mirageyep.personalagent.core.ui

import android.app.Activity
import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.ElapsedTime
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class AppLockTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(SupervisorJob())
    private val visibility = AppVisibility().apply { register(app) }
    private val stored = MutableStateFlow<AppSettings?>(null)
    private var now = 1_000_000L
    private val screen = Robolectric.buildActivity(Activity::class.java)

    private val repository =
        object : SettingsRepository {
            override val settings: Flow<AppSettings> = stored.filterNotNull()

            override suspend fun update(transform: (AppSettings) -> AppSettings) {
                stored.value = transform(stored.value ?: AppSettings())
            }
        }

    @After
    fun tearDown() {
        scope.cancel()
        app.unregisterActivityLifecycleCallbacks(visibility)
    }

    private fun lock() = AppLock(visibility, repository, ElapsedTime { now }, scope).also { idle() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun set(on: Boolean, after: Int = 1) {
        stored.value = AppSettings(appLock = on, appLockAfter = after)
        idle()
    }

    private fun leave() = screen.pause().stop()

    private fun comeBack() = screen.restart().resume()

    private fun away(millis: Long) {
        leave()
        now += millis
        comeBack()
    }

    @Test
    fun `a new process always asks, and only once the settings are known`() {
        val lock = lock()
        screen.setup()
        assertThat(lock.state).isEqualTo(AppLock.State.UNKNOWN)
        set(on = true)
        assertThat(lock.state).isEqualTo(AppLock.State.LOCKED)
        lock.opened()
        assertThat(lock.state).isEqualTo(AppLock.State.OPEN)
    }

    @Test
    fun `without the lock it is open and stays open`() {
        val lock = lock()
        set(on = false)
        screen.setup()
        away(3_600_000)
        assertThat(lock.state).isEqualTo(AppLock.State.OPEN)
    }

    @Test
    fun `the time counts from leaving`() {
        val lock = lock()
        set(on = true, after = 1)
        screen.setup()
        lock.opened()
        now += 3_600_000
        assertThat(lock.state).isEqualTo(AppLock.State.OPEN)
        away(59_999)
        assertThat(lock.state).isEqualTo(AppLock.State.OPEN)
        // Each time anew, not added up.
        away(59_999)
        assertThat(lock.state).isEqualTo(AppLock.State.OPEN)
        away(60_000)
        assertThat(lock.state).isEqualTo(AppLock.State.LOCKED)
        // Leaving and coming back does not open it.
        away(1)
        assertThat(lock.state).isEqualTo(AppLock.State.LOCKED)
    }

    @Test
    fun `at once means at once, but a rotation is not leaving`() {
        val lock = lock()
        set(on = true, after = 0)
        screen.setup()
        lock.opened()
        repeat(3) { screen.recreate() }
        assertThat(lock.state).isEqualTo(AppLock.State.OPEN)
        away(0)
        assertThat(lock.state).isEqualTo(AppLock.State.LOCKED)
    }

    @Test
    fun `it is closed before anybody hears that Cupcake is visible`() {
        val lock = lock()
        set(on = true, after = 0)
        screen.setup()
        lock.opened()
        leave()
        var seen: AppLock.State? = null
        val wrapped = visibility.listener!!
        visibility.listener =
            object : AppVisibility.Listener {
                override fun onEnter() {
                    wrapped.onEnter()
                    assertThat(visibility.visible.value).isFalse()
                    seen = lock.state
                }

                override fun onLeave() = wrapped.onLeave()
            }
        screen.restart()
        assertThat(seen).isEqualTo(AppLock.State.LOCKED)
    }

    @Test
    fun `a check that passes while the prompt has stopped the app counts as coming in`() {
        val lock = lock()
        set(on = true, after = 0)
        screen.setup()
        leave()
        lock.opened()
        comeBack()
        assertThat(lock.state).isEqualTo(AppLock.State.OPEN)
        away(0)
        assertThat(lock.state).isEqualTo(AppLock.State.LOCKED)
    }

    @Test
    fun `turning it on closes nothing before the next leaving, turning it off opens`() {
        val lock = lock()
        set(on = false)
        screen.setup()
        set(on = true, after = 0)
        assertThat(lock.state).isEqualTo(AppLock.State.OPEN)
        away(0)
        assertThat(lock.state).isEqualTo(AppLock.State.LOCKED)
        set(on = false)
        assertThat(lock.state).isEqualTo(AppLock.State.OPEN)
    }
}
