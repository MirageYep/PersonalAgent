package io.github.mirageyep.personalagent.data.speech

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.speech.SpeakerState
import io.github.mirageyep.personalagent.domain.speech.Spoken
import java.time.Duration
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowTextToSpeech

/** Robolectric's own ends every sentence at once. This one goes on until the test says that it is done. */
@Implements(TextToSpeech::class)
class SlowTextToSpeech : ShadowTextToSpeech() {
    val spoken = mutableListOf<String>()

    @Implementation
    override fun speak(text: CharSequence, queueMode: Int, params: Bundle?, utteranceId: String?): Int {
        spoken += text.toString()
        return TextToSpeech.SUCCESS
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, shadows = [SlowTextToSpeech::class])
class AndroidSpeakerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val speaker = AndroidSpeaker(context, Dispatchers.Unconfined)
    private val audio = shadowOf(context.getSystemService(AudioManager::class.java))
    private val engine get() = Shadow.extract<SlowTextToSpeech>(ShadowTextToSpeech.getLastTextToSpeechInstance())
    private val pieces = listOf(Spoken("One.", null), Spoken("二。", "zh"), Spoken("Three.", null))

    @After
    fun end() = speaker.close()

    private fun voice(name: String, locale: Locale, online: Boolean = false, vararg features: String) =
        ShadowTextToSpeech.addVoice(
            Voice(name, locale, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, online, features.toSet())
        )

    private fun idle(seconds: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    private fun start(result: Int = TextToSpeech.SUCCESS) {
        idle()
        engine.onInitListener.onInit(result)
        idle()
    }

    private fun read(id: String = "a", all: List<Spoken> = pieces) {
        speaker.read(id, all)
        start()
    }

    private fun bothVoices() {
        voice("en", Locale.US)
        voice("zh", Locale.CHINA)
    }

    @Test
    fun `reads all pieces in order and gives the sound back`() {
        bothVoices()
        read()
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Reading("a"))
        assertThat(engine.spoken).containsExactly("One.", "二。", "Three.").inOrder()
        assertThat(audio.lastAudioFocusRequest.audioFocusRequest.focusGain)
            .isEqualTo(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        engine.utteranceProgressListener.onDone("1:0")
        idle()
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Reading("a"))
        engine.utteranceProgressListener.onDone("1:2")
        idle()
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Quiet)
        assertThat(audio.lastAbandonedAudioFocusRequest).isNotNull()
    }

    @Test
    fun `an online voice and one that is not loaded do not count`() {
        voice("net", Locale.US, online = true)
        voice("missing", Locale.US, false, TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        voice("zh", Locale.CHINA)
        read()
        assertThat((speaker.state.value as SpeakerState.NoVoice).language).startsWith("en")
        assertThat(engine.spoken).isEmpty()
        assertThat(engine.isShutdown).isTrue()
    }

    @Test
    fun `a sentence in a language without a voice is left out`() {
        voice("en", Locale.US)
        read()
        assertThat(engine.spoken).containsExactly("One.", "Three.").inOrder()
    }

    @Test
    fun `stops when the headphones go or another app plays, but not for a notification`() {
        bothVoices()
        read()
        val listener = audio.lastAudioFocusRequest.listener
        listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Reading("a"))
        listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        idle()
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Quiet)
        assertThat(engine.isStopped).isTrue()

        speaker.read("b", pieces)
        idle()
        context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        idle()
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Quiet)
    }

    @Test
    fun `a voice app that does not start, and one that dies`() {
        bothVoices()
        speaker.read("a", pieces)
        idle(seconds = 6)
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Failed)
        speaker.read("a", pieces)
        start(TextToSpeech.ERROR)
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Failed)
        read()
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Reading("a"))
        idle(seconds = 6)
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Failed)
    }

    @Test
    fun `stopped while the voice app still starts, the next reading waits for it`() {
        bothVoices()
        speaker.read("a", pieces)
        idle()
        speaker.stop()
        speaker.read("b", pieces)
        idle()
        assertThat(engine.spoken).isEmpty()
        start()
        assertThat(engine.spoken).hasSize(3)
        // The end of the old one does not end the new one.
        engine.utteranceProgressListener.onDone("1:2")
        idle()
        assertThat(speaker.state.value).isEqualTo(SpeakerState.Reading("b"))
        speaker.close()
        assertThat(engine.isShutdown).isTrue()
    }
}
