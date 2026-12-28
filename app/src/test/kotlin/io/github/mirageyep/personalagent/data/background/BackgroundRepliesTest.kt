package io.github.mirageyep.personalagent.data.background

import android.app.Activity
import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.mirageyep.personalagent.core.common.AppIntents
import io.github.mirageyep.personalagent.core.ui.AppVisibility
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.testing.FakeLlmGateway
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager

/** Replies that go on in the background (DEC-023), with the real coordinator and service and a scripted model. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
class BackgroundRepliesTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    @Inject lateinit var replies: BackgroundReplies

    @Inject lateinit var visibility: AppVisibility

    @Inject lateinit var coordinator: GenerationCoordinator

    @Inject lateinit var gateway: FakeLlmGateway

    @Inject lateinit var providers: ProviderRepository

    @Inject lateinit var models: ModelRepository

    @Inject lateinit var personas: PersonaRepository

    @Inject lateinit var settings: SettingsRepository

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val screen = Robolectric.buildActivity(Activity::class.java).get()
    private val rest = CompletableDeferred<Unit>()
    private lateinit var chat: String

    @Before
    fun startReplying() {
        hilt.inject()
        gateway.reply = {
            emit(StreamEvent.TextDelta("Hello"))
            rest.await()
            emit(StreamEvent.Completed(StopReason.END_TURN, null))
        }
        visibility.onActivityStarted(screen)
        scope.launch { replies.watch() }
        chat =
            runBlocking {
                personas.ensureBuiltins()
                providers.saveProvider(testProvider())
                providers.setApiKey("p1", "sk-test-background")
                models.saveModels(listOf(testModel()))
                settings.update { it.copy(activeModelRef = "m1") }
                coordinator.startConversation("Hi")
            }
        waitFor("the reply to stream") { gateway.streamed.isNotEmpty() }
    }

    @After
    fun stop() {
        rest.complete(Unit)
        scope.cancel()
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertWithMessage("waited for $what").that(System.nanoTime()).isLessThan(end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
    }

    private fun leave() = visibility.onActivityStopped(screen)

    private fun comeBack() = visibility.onActivityStarted(screen)

    private fun startRequest(): Intent {
        waitFor("the service to be started") { shadowOf(app).peekNextStartedService() != null }
        return shadowOf(app).nextStartedService
    }

    private fun run(request: Intent): ServiceController<ReplyService> =
        Robolectric.buildService(ReplyService::class.java, request).create().startCommand(0, 1)

    private fun ServiceController<ReplyService>.ended() = shadowOf(get()).isStoppedBySelf

    @Test
    fun `leaving during a reply starts the service, and coming back ends it`() {
        // On screen there is no service and no notification.
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertThat(shadowOf(app).peekNextStartedService()).isNull()

        leave()
        val request = startRequest()
        assertThat(request.component!!.className).isEqualTo(ReplyService::class.java.name)
        val service = run(request)
        val shown = shadowOf(service.get()).lastForegroundNotification
        assertThat(shown.extras.getString(Notification.EXTRA_TITLE)).isEqualTo("Cupcake is still replying")
        assertThat(service.get().foregroundServiceType).isEqualTo(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        val opens = shadowOf(shown.contentIntent).savedIntent
        assertThat(opens.getStringExtra(AppIntents.EXTRA_CONVERSATION_ID)).isEqualTo(chat)
        val awake = ShadowPowerManager.getLatestWakeLock()
        assertThat(awake.isHeld).isTrue()
        assertThat(service.ended()).isFalse()

        comeBack()
        waitFor("the service to end") { service.ended() }
        service.destroy()
        assertThat(awake.isHeld).isFalse()

        // Each time Cupcake is left, the reply is kept again.
        leave()
        assertThat(startRequest().component!!.className).isEqualTo(ReplyService::class.java.name)
    }

    @Test
    fun `the service ends with the reply`() {
        leave()
        val service = run(startRequest())
        rest.complete(Unit)
        waitFor("the service to end") { service.ended() }
        assertThat(coordinator.live.value[chat]!!.status).isEqualTo(MessageStatus.COMPLETE)
        assertThat(shadowOf(app).peekNextStartedService()).isNull()
    }

    @Test
    fun `a reply that ends while the service starts still gets its notification before the service ends`() {
        leave()
        val request = startRequest()
        rest.complete(Unit)
        waitFor("the reply to end") { replies.needed.isEmpty }
        val service = run(request)
        assertThat(shadowOf(service.get()).lastForegroundNotification).isNotNull()
        assertThat(service.ended()).isTrue()
    }

    @Test
    fun `leaving again before the service has ended keeps the reply`() {
        leave()
        val service = run(startRequest())
        comeBack()
        waitFor("the service to be told to end") { service.ended() }
        leave()
        startRequest()
        // Android ignores the older stop and hands the newer start to the same service, which answers to it from then on.
        service.startCommand(0, 2)
        rest.complete(Unit)
        waitFor("the service to end") { shadowOf(service.get()).stopSelfId == 2 }
    }

    @Test
    fun `when Android's time for the service is used up, the reply goes on without it`() {
        leave()
        val service = run(startRequest())
        service.get().onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        assertThat(service.ended()).isTrue()
        service.destroy()

        val refused = Robolectric.buildService(ReplyService::class.java).create()
        shadowOf(refused.get()).setThrowInStartForeground(ForegroundServiceStartNotAllowedException("used up"))
        refused.startCommand(0, 1)
        assertThat(refused.ended()).isTrue()

        rest.complete(Unit)
        waitFor("the reply to end") { coordinator.live.value[chat]!!.status == MessageStatus.COMPLETE }
    }

    /** Work of a scheduled task: whether it began, when it may end, and what [BackgroundReplies.keep] said. */
    private inner class Work {
        var began = false
        val end = CompletableDeferred<Unit>()
        val kept =
            scope.async {
                replies.keep("t1") {
                    began = true
                    end.await()
                }
            }
    }

    private fun endReply() {
        rest.complete(Unit)
        waitFor("the reply to end") { coordinator.live.value[chat]!!.status == MessageStatus.COMPLETE }
    }

    @Test
    fun `a task begins only once the service runs, and the service ends with it`() {
        endReply()
        leave()
        val work = Work()
        val request = startRequest()
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(work.began).isFalse()

        val service = run(request)
        waitFor("the task to begin") { work.began }
        val shown = shadowOf(service.get()).lastForegroundNotification
        assertThat(shown.extras.getString(Notification.EXTRA_TITLE)).isEqualTo("Cupcake is running a task")
        assertThat(service.ended()).isFalse()

        work.end.complete(Unit)
        waitFor("the service to end") { service.ended() }
        assertThat(runBlocking { work.kept.await() }).isTrue()
        assertThat(replies.needed.isEmpty).isTrue()
    }

    @Test
    fun `on screen, or with the service up for a reply, a task begins at once`() {
        val onScreen = Work()
        waitFor("the task to begin") { onScreen.began }
        assertThat(shadowOf(app).peekNextStartedService()).isNull()
        onScreen.end.complete(Unit)

        leave()
        val service = run(startRequest())
        val besides = Work()
        waitFor("the second task to begin") { besides.began }
        // The reply still needs the service when the task has ended.
        besides.end.complete(Unit)
        waitFor("the task to end") { replies.needed == Needed(chats = setOf(chat)) }
        assertThat(service.ended()).isFalse()
        rest.complete(Unit)
        waitFor("the service to end") { service.ended() }
    }

    @Test
    fun `a task does not begin when Android refuses the service, and the next one tries again`() {
        endReply()
        leave()
        val refused = Work()
        startRequest()
        val service = Robolectric.buildService(ReplyService::class.java).create()
        shadowOf(service.get()).setThrowInStartForeground(ForegroundServiceStartNotAllowedException("used up"))
        service.startCommand(0, 1)
        waitFor("the refusal") { refused.kept.isCompleted }
        assertThat(runBlocking { refused.kept.await() }).isFalse()
        assertThat(refused.began).isFalse()
        service.destroy()

        val next = Work()
        run(startRequest())
        waitFor("the next task to begin") { next.began }
        next.end.complete(Unit)
    }

    @Test
    fun `a task that asks again at once after a refusal gets the service`() {
        endReply()
        leave()
        val both = scope.async { replies.keep("t1") {} to replies.keep("t1") {} }
        startRequest()
        replies.onRefused()
        run(startRequest())
        waitFor("the second one to end") { both.isCompleted }
        assertThat(runBlocking { both.await() }).isEqualTo(false to true)
    }

    @Test
    fun `a task does not begin when Android never starts the service`() = runTest {
        endReply()
        leave()
        var began = false
        // Virtual time: the wait is over at once.
        assertThat(replies.keep("t1") { began = true }).isFalse()
        assertThat(began).isFalse()
    }
}
