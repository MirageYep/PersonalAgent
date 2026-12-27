package io.github.mirageyep.personalagent.feature.providers

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.core.qr.QrCodes
import io.github.mirageyep.personalagent.core.qr.QrPictures
import io.github.mirageyep.personalagent.testing.Shot
import io.github.mirageyep.personalagent.testing.save
import io.github.mirageyep.personalagent.testing.shoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class ScanViewModelTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val relay =
        "ccswitch://v1/import?resource=provider&app=claude&name=R&endpoint=https://relay.example&apiKey=sk-test-1"
    private val ours = "personalagent://import?v=1&data=abc"
    private val site = "https://a.example"

    @Before
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel() = ScanViewModel(
        QrPictures(ApplicationProvider.getApplicationContext<Application>(), StandardTestDispatcher(testScheduler))
    )

    private fun picture(vararg codes: String): String =
        codes.map { shoot(checkNotNull(QrCodes.encode(it)), 5.0) }.reduce(Shot::beside).save(tmp.newFile())

    @Test
    fun `the first import link ends the scan`() = runTest {
        val viewModel = viewModel()
        viewModel.foundFlow.test {
            viewModel.onCode(site)
            runCurrent()
            expectNoEvents()
            viewModel.onCode(relay)
            viewModel.onCode(relay)
            viewModel.onCode(ours)
            viewModel.onPicture(picture(ours))
            assertThat(awaitItem()).isEqualTo(relay)
            advanceTimeBy(10_000)
            expectNoEvents()
        }
        assertThat(viewModel.progress.value.toString()).doesNotContain("sk-test")
    }

    @Test
    fun `another code leaves a hint for as long as it is in sight`() = runTest {
        val viewModel = viewModel()
        repeat(3) {
            viewModel.onCode("WIFI:S:guests;T:nopass;;")
            advanceTimeBy(3_000)
            assertThat(viewModel.progress.value.hint).isEqualTo(ScanHint.NOT_IMPORT)
        }
        advanceTimeBy(1_001)
        assertThat(viewModel.progress.value.hint).isNull()
    }

    @Test
    fun `a picture with one import link leads on, whatever else is in it`() = runTest {
        for (codes in listOf(listOf(relay), listOf(ours, site), listOf(ours, ours))) {
            val viewModel = viewModel()
            viewModel.foundFlow.test {
                viewModel.onPicture(picture(*codes.toTypedArray()))
                assertThat(viewModel.progress.value.reading).isTrue()
                assertThat(awaitItem()).isEqualTo(codes.first())
            }
            assertThat(viewModel.progress.value).isEqualTo(ScanProgress())
        }
    }

    @Test
    fun `any other picture says what is wrong with it, for good`() = runTest {
        val viewModel = viewModel()
        val text = tmp.newFile().apply { writeText("no picture") }
        val blank = Shot(300, 300, ByteArray(90_000) { -1 }).save(tmp.newFile())
        val expected =
            mapOf(
                picture(ours, relay) to ScanHint.SEVERAL,
                picture(site) to ScanHint.NOT_IMPORT,
                blank to ScanHint.NO_CODE,
                "file://${text.path}" to ScanHint.UNREADABLE
            )
        viewModel.foundFlow.test {
            for ((picture, hint) in expected) {
                // What the camera saw before does not take the answer away.
                viewModel.onCode(site)
                runCurrent()
                viewModel.onPicture(picture)
                assertThat(viewModel.progress.value).isEqualTo(ScanProgress(reading = true))
                advanceTimeBy(10_000)
                assertWithMessage(picture).that(viewModel.progress.value).isEqualTo(ScanProgress(hint))
            }
            expectNoEvents()
        }
    }
}
