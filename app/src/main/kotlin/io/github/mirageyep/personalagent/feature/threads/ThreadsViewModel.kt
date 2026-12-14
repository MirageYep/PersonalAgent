package io.github.mirageyep.personalagent.feature.threads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class ThreadsViewModel
@Inject
constructor(conversations: ConversationRepository) : ViewModel() {
    /** Null while loading. */
    val conversations: StateFlow<List<Conversation>?> =
        conversations.observeConversations().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
