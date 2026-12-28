package io.github.mirageyep.personalagent.data.speech

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.speech.ModelDownloadListener
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.speech.Recognizer
import io.github.mirageyep.personalagent.domain.speech.SpeechError
import io.github.mirageyep.personalagent.domain.speech.SpeechEvent
import io.github.mirageyep.personalagent.domain.speech.SpeechLanguage
import java.time.Duration
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowSpeechRecognizer
import org.robolectric.shadows.ShadowSpeechRecognizerImpl

/** A service that loads a language only for a request without a listener, as Android's own class does by default. */
@Implements(className = "android.speech.SpeechRecognizerImpl", isInAndroidSdk = false)
class SilentDownloads : ShadowSpeechRecognizerImpl() {
    @Implementation(minSdk = 34)
    fun triggerModelDownload(request: Intent, executor: Executor, listener: ModelDownloadListener) =
        executor.execute { listener.onError(SpeechRecognizer.ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS) }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AndroidSpeechInputTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val input = AndroidSpeechInput(context)
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private val events = ArrayList<SpeechEvent>()
    private val audio = shadowOf(context.getSystemService(AudioManager::class.java))
    private val android get() = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())

    @Before
    fun phone() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        install("com.speech", "Speech app")
    }

    @After
    fun end() = scope.cancel()

    private fun install(name: String, label: String) {
        val service = ComponentName(name, "$name.Service")
        shadowOf(context.packageManager).run {
            installPackage(
                PackageInfo().apply {
                    packageName = name
                    applicationInfo =
                        ApplicationInfo().apply {
                            packageName = name
                            nonLocalizedLabel = label
                        }
                }
            )
            addOrUpdateService(
                ServiceInfo().apply {
                    packageName = name
                    this.name = service.className
                    nonLocalizedLabel = label
                }
            )
            addIntentFilterForService(service, IntentFilter(RecognitionService.SERVICE_INTERFACE))
        }
    }

    private fun choose(name: String) =
        Settings.Secure.putString(context.contentResolver, "voice_recognition_service", "$name/$name.Service")

    private fun idle(seconds: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    private fun <T> ask(block: suspend () -> T): Deferred<T> = scope.async { block() }.also { idle() }

    private fun listen(recognizer: Recognizer = Recognizer.OnPhone): Job =
        scope.launch { input.listen(recognizer, "en-US").collect { events += it } }.also { idle() }

    private fun texts(text: String) =
        Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) }

    @Test
    fun `the phone does not listen when its app is disabled`() {
        install("com.own", "Own")
        input.phoneApp = { "com.own" }
        assertThat(ask(input::recognizers).getCompleted()).contains(Recognizer.OnPhone)
        shadowOf(context.packageManager).getInternalMutablePackageInfo("com.own").applicationInfo!!.enabled = false
        assertThat(ask(input::recognizers).getCompleted())
            .containsExactly(Recognizer.SpeechApp("com.speech", "Speech app"))
        input.phoneApp = { "com.not.visible" }
        assertThat(ask(input::recognizers).getCompleted()).contains(Recognizer.OnPhone)
    }

    @Test
    fun `the phone comes first, and the app is the chosen one`() {
        install("com.other", "Other")
        choose("com.other")
        assertThat(ask(input::recognizers).getCompleted())
            .containsExactly(Recognizer.OnPhone, Recognizer.SpeechApp("com.other", "Other")).inOrder()
        choose("com.speech")
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(false)
        assertThat(ask(input::recognizers).getCompleted())
            .containsExactly(Recognizer.SpeechApp("com.speech", "Speech app"))
        // Consent belongs to the app that was named.
        listen(Recognizer.SpeechApp("com.other", "Other"))
        assertThat(events).containsExactly(SpeechEvent.Failed(SpeechError.STOPPED))
    }

    @Test
    fun `only the phone itself is asked to stay offline`() {
        val phone = listen()
        android.lastRecognizerIntent.run {
            assertThat(getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)).isTrue()
            assertThat(getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)).isTrue()
            assertThat(getBooleanExtra(RecognizerIntent.EXTRA_MASK_OFFENSIVE_WORDS, true)).isFalse()
            assertThat(getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)).isEqualTo("en-US")
        }
        phone.cancel()
        idle()
        listen(Recognizer.SpeechApp("com.speech", "Speech app"))
        assertThat(android.lastRecognizerIntent.hasExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE)).isFalse()
    }

    @Test
    fun `one utterance, and then everything is given back`() {
        val job = listen()
        val focus = audio.lastAudioFocusRequest.audioFocusRequest
        assertThat(focus.focusGain).isEqualTo(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        android.triggerOnReadyForSpeech(Bundle())
        android.triggerOnRmsChanged(4f)
        android.triggerOnPartialResults(texts("hello"))
        idle(seconds = 30)
        android.triggerOnResults(texts("hello there"))
        idle()
        assertThat(events).containsExactly(
            SpeechEvent.Ready,
            SpeechEvent.Level(0.5f),
            SpeechEvent.Partial("hello"),
            SpeechEvent.Heard("hello there")
        ).inOrder()
        assertThat(job.isCompleted).isTrue()
        assertThat(android.isDestroyed).isTrue()
        assertThat(audio.lastAbandonedAudioFocusRequest).isEqualTo(focus)
    }

    @Test
    fun `cancelling ends the recognizer`() {
        val job = listen()
        android.triggerOnReadyForSpeech(Bundle())
        job.cancel()
        idle()
        assertThat(android.isDestroyed).isTrue()
        assertThat(audio.lastAbandonedAudioFocusRequest).isNotNull()
    }

    @Test
    fun `no answer after the start, and none after the end`() {
        listen()
        idle(seconds = 4)
        assertThat(events).isEmpty()
        idle(seconds = 2)
        assertThat(events).containsExactly(SpeechEvent.Failed(SpeechError.STOPPED))
        assertThat(android.isDestroyed).isTrue()

        events.clear()
        listen()
        android.triggerOnReadyForSpeech(Bundle())
        input.finish()
        idle(seconds = 6)
        assertThat(events).containsExactly(SpeechEvent.Ready, SpeechEvent.Failed(SpeechError.STOPPED)).inOrder()
    }

    @Test
    fun `after two minutes it finishes by itself`() {
        listen()
        android.triggerOnReadyForSpeech(Bundle())
        idle(seconds = 119)
        assertThat(events).containsExactly(SpeechEvent.Ready)
        idle(seconds = 2)
        android.triggerOnResults(texts("long"))
        idle()
        assertThat(events.last()).isEqualTo(SpeechEvent.Heard("long"))
    }

    @Test
    fun `every error has a meaning`() {
        val expected =
            mapOf(
                1 to SpeechError.UNREACHABLE,
                2 to SpeechError.UNREACHABLE,
                3 to SpeechError.STOPPED,
                4 to SpeechError.UNREACHABLE,
                5 to SpeechError.STOPPED,
                6 to SpeechError.NOTHING_HEARD,
                7 to SpeechError.NOTHING_HEARD,
                8 to SpeechError.BUSY,
                9 to SpeechError.NO_PERMISSION,
                10 to SpeechError.BUSY,
                11 to SpeechError.STOPPED,
                12 to SpeechError.NO_LANGUAGE,
                13 to SpeechError.NO_LANGUAGE
            )
        assertThat(expected.keys.associateWith(AndroidSpeechInput::errorOf)).isEqualTo(expected)
        listen()
        android.triggerOnError(SpeechRecognizer.ERROR_NETWORK)
        idle()
        assertThat(events).containsExactly(SpeechEvent.Failed(SpeechError.UNREACHABLE))
        events.clear()
        listen()
        android.triggerOnResults(texts(" "))
        idle()
        assertThat(events).containsExactly(SpeechEvent.Failed(SpeechError.NOTHING_HEARD))
    }

    @Test
    fun `languages, or null when it does not say`() {
        val languages = ask { input.languages(Recognizer.OnPhone) }
        val support =
            RecognitionSupport.Builder().addInstalledOnDeviceLanguage("en-US")
                .addPendingOnDeviceLanguage("de-DE").addSupportedOnDeviceLanguage("zh-CN").build()
        android.triggerSupportResult(support)
        idle()
        assertThat(languages.getCompleted()).containsExactly(
            SpeechLanguage("en-US", SpeechLanguage.State.READY),
            SpeechLanguage("de-DE", SpeechLanguage.State.LOADING),
            SpeechLanguage("zh-CN", SpeechLanguage.State.LOADABLE)
        ).inOrder()
        assertThat(android.isDestroyed).isTrue()

        val silent = ask { input.languages(Recognizer.OnPhone) }
        idle(seconds = 6)
        assertThat(silent.getCompleted()).isNull()
    }

    @Test
    @Config(shadows = [SilentDownloads::class])
    fun `a service that cannot say how far it is still loads`() {
        val answer = ask { input.load(Recognizer.OnPhone, "de-DE") }
        val request = android.latestModelDownloadIntent
        assertThat(request?.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)).isEqualTo("de-DE")
        idle(seconds = 6)
        assertThat(answer.getCompleted()).isTrue()
    }

    @Test
    @Config(sdk = [31])
    fun `Android 12 does not say its languages and loads none`() {
        assertThat(ask { input.languages(Recognizer.OnPhone) }.getCompleted()).isNull()
        assertThat(ask { input.load(Recognizer.OnPhone, "de-DE") }.getCompleted()).isFalse()
    }
}
