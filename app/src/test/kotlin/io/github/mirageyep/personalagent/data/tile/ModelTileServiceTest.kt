package io.github.mirageyep.personalagent.data.tile

import android.app.Application
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.mirageyep.personalagent.MainActivity
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.feature.launch.LaunchRequest
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers

/** The phone around the tile. Robolectric's own shadow knows neither a PIN nor opening a [PendingIntent]. */
@Implements(TileService::class)
class PhoneShadow {
    private val tile = ReflectionHelpers.callConstructor(Tile::class.java)

    /** Locked with a PIN. */
    var pinLocked = false

    /** What runs once the phone is unlocked. */
    var afterUnlock: Runnable? = null
        private set
    val opened = mutableListOf<PendingIntent>()

    @Implementation
    fun getQsTile(): Tile = tile

    @Implementation
    fun isLocked() = pinLocked

    @Implementation
    fun isSecure() = pinLocked

    @Implementation
    fun unlockAndRun(action: Runnable) {
        afterUnlock = action
    }

    @Implementation
    fun startActivityAndCollapse(intent: PendingIntent) {
        opened += intent
    }
}

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, shadows = [PhoneShadow::class])
class ModelTileServiceTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    @Inject lateinit var providers: ProviderRepository

    @Inject lateinit var models: ModelRepository

    @Inject lateinit var settings: SettingsRepository

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val service by lazy { Robolectric.buildService(ModelTileService::class.java).create().get() }
    private val phone by lazy { Shadow.extract<PhoneShadow>(service) }

    @Before
    fun setUp() {
        hilt.inject()
        runBlocking {
            providers.saveProvider(testProvider())
            models.saveModels(
                listOf(
                    testModel("claude", displayName = "Claude").copy(favorite = true),
                    testModel("opus", modelId = "claude-opus-5-5", displayName = "Opus").copy(favorite = true)
                )
            )
            settings.update { it.copy(activeModelRef = "claude") }
        }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertWithMessage("waited for $what").that(System.nanoTime()).isLessThan(end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
    }

    private fun default() = runBlocking { settings.settings.first().activeModelRef }

    private fun waitForLabel(label: String) = waitFor("the label $label") { service.qsTile.label == label }

    @Test
    fun `shows the default model, and a tap moves to the next favorite without opening anything`() {
        service.onStartListening()
        waitForLabel("Claude")
        val tile = service.qsTile
        assertThat(tile.subtitle).isEqualTo("Anthropic")
        assertThat(tile.contentDescription).isEqualTo("Cupcake, default model: Claude")
        assertThat(tile.state).isEqualTo(Tile.STATE_INACTIVE)

        service.onClick()
        waitForLabel("Opus")
        assertThat(default()).isEqualTo("opus")

        // Not listening: the change is made all the same.
        service.onStopListening()
        service.onClick()
        waitFor("the change") { default() == "claude" }
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(tile.label).isEqualTo("Opus")
        assertThat(phone.opened).isEmpty()
    }

    @Test
    fun `without a model it says so, and a tap opens the sheet with the models`() {
        runBlocking { providers.deleteProvider("p1") }
        service.onStartListening()
        waitForLabel("Cupcake model")
        assertThat(service.qsTile.subtitle).isEqualTo("Choose a model")
        assertThat(service.qsTile.contentDescription).isEqualTo("Cupcake model, Choose a model")

        service.onClick()
        waitFor("Cupcake to open") { phone.opened.isNotEmpty() }
        val opened = shadowOf(phone.opened.single())
        assertThat(opened.isImmutable).isTrue()
        val intent = opened.savedIntent
        assertThat(intent.component).isEqualTo(ComponentName(app, MainActivity::class.java))
        assertThat(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
        assertThat(LaunchRequest.of(intent)).isEqualTo(LaunchRequest.SwitchModel)
    }

    @Test
    fun `on a locked phone nothing changes before it is unlocked`() {
        phone.pinLocked = true
        service.onStartListening()
        waitForLabel("Claude")
        service.onClick()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(default()).isEqualTo("claude")

        phone.afterUnlock!!.run()
        waitForLabel("Opus")
    }

    @Test
    fun `only Android can bind it, as an active tile, and a long press opens Settings`() {
        val manager = app.packageManager
        val flags = PackageManager.ComponentInfoFlags.of(PackageManager.GET_META_DATA.toLong())
        val info = manager.getServiceInfo(ComponentName(app, ModelTileService::class.java), flags)
        assertThat(info.exported).isTrue()
        assertThat(info.permission).isEqualTo("android.permission.BIND_QUICK_SETTINGS_TILE")
        assertThat(info.metaData.getBoolean(TileService.META_DATA_ACTIVE_TILE)).isTrue()
        assertThat(info.metaData.getString(TileService.META_DATA_TILE_CATEGORY))
            .isEqualTo(TileService.CATEGORY_UTILITIES)
        assertThat(info.icon).isEqualTo(R.drawable.ic_stat_cupcake)
        assertThat(info.loadLabel(manager).length).isAtMost(18)

        val longPress = Intent(TileService.ACTION_QS_TILE_PREFERENCES).setPackage(app.packageName)
        assertThat(manager.resolveActivity(longPress, PackageManager.ResolveInfoFlags.of(0))!!.activityInfo.name)
            .isEqualTo(MainActivity::class.java.name)
        assertThat(LaunchRequest.of(longPress)).isEqualTo(LaunchRequest.OpenSettings)
    }
}
