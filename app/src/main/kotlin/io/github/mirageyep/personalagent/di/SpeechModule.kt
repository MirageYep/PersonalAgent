package io.github.mirageyep.personalagent.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.mirageyep.personalagent.data.speech.AndroidSpeaker
import io.github.mirageyep.personalagent.data.speech.AndroidSpeechInput
import io.github.mirageyep.personalagent.domain.speech.Speaker
import io.github.mirageyep.personalagent.domain.speech.SpeechInput

@Module
@InstallIn(SingletonComponent::class)
abstract class SpeechModule {
    @Binds
    abstract fun speechInput(impl: AndroidSpeechInput): SpeechInput

    /** Not a singleton: a page that goes lets its own voice go. */
    @Binds
    abstract fun speaker(impl: AndroidSpeaker): Speaker
}
