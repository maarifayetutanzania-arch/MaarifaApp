package com.maarifa.app.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.firebase.Timestamp
import com.google.firebase.functions.FirebaseFunctionsException
import com.maarifa.app.data.model.ChatMessage
import com.maarifa.app.data.model.Conversation
import com.maarifa.app.data.model.TeacherDirectoryEntry
import com.maarifa.app.data.repository.AuthRepository
import com.maarifa.app.data.repository.ChatRepository
import com.maarifa.app.util.Resource
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Date

data class ChatUiState(
    val isLoading: Boolean = true,
    val isLoadingTeachers: Boolean = false,
    val isSending: Boolean = false,
    val isPremium: Boolean = false,
    val premiumExpiresAt: Date? = null,
    val userRole: String = "",
    val teachers: List<TeacherDirectoryEntry> = emptyList(),
    val conversations: List<Conversation> = emptyList(),
    val messages: List<ChatMessage> = emptyList(),
    val errorMessage: String? = null,
    val premiumRequired: Boolean = false
) {
    val hasActivePremium: Boolean
        get() = userRole == "STUDENT" && isPremium &&
            premiumExpiresAt?.after(Date()) == true
}

class ChatViewModel(
    private val chatRepository: ChatRepository,
    private val authRepository: AuthRepository
) : ViewModel() {
    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var messageJob: Job? = null

    init {
        val userId = authRepository.currentUserId
        if (userId != null) {
            chatRepository.observeConversations(userId).onEach { result ->
                _state.update { current ->
                    when (result) {
                        is Resource.Success -> current.copy(
                            isLoading = false,
                            conversations = result.data,
                            errorMessage = null
                        )
                        is Resource.Error -> current.copy(
                            isLoading = false,
                            errorMessage = result.message
                        )
                        Resource.Loading -> current.copy(isLoading = true)
                    }
                }
            }.launchIn(viewModelScope)

            chatRepository.observeOwnProfile(userId).onEach { result ->
                when (result) {
                    is Resource.Success -> {
                        val profile = result.data
                        val expiry = when (val value = profile?.get("premiumExpiresAt")) {
                            is Timestamp -> value.toDate()
                            is Date -> value
                            else -> null
                        }
                        _state.update {
                            it.copy(
                                isPremium = profile?.get("isPremium") == true,
                                premiumExpiresAt = expiry,
                                userRole = profile?.get("role") as? String ?: ""
                            )
                        }
                    }
                    is Resource.Error -> _state.update { it.copy(errorMessage = result.message) }
                    Resource.Loading -> Unit
                }
            }.launchIn(viewModelScope)
        } else {
            _state.update { it.copy(isLoading = false, errorMessage = "Sign in to use chat.") }
        }
    }

    fun loadTeachers() = viewModelScope.launch {
        _state.update { it.copy(isLoadingTeachers = true, errorMessage = null) }
        when (val result = chatRepository.listVerifiedTeachers()) {
            is Resource.Success -> _state.update {
                it.copy(isLoadingTeachers = false, teachers = result.data, errorMessage = null)
            }
            is Resource.Error -> _state.update {
                it.copy(isLoadingTeachers = false, errorMessage = result.message)
            }
            Resource.Loading -> Unit
        }
    }

    fun startConversation(teacherId: String, onStarted: (String) -> Unit) {
        if (_state.value.userRole == "STUDENT" && !_state.value.hasActivePremium) {
            _state.update { it.copy(premiumRequired = true) }
            return
        }
        viewModelScope.launch {
            when (val result = chatRepository.startConversation(teacherId)) {
                is Resource.Success -> onStarted(result.data)
                is Resource.Error -> {
                    if (result.throwable is FirebaseFunctionsException &&
                        result.throwable.code == FirebaseFunctionsException.Code.PERMISSION_DENIED
                    ) {
                        _state.update { it.copy(premiumRequired = true) }
                    } else {
                        _state.update { it.copy(errorMessage = result.message) }
                    }
                }
                Resource.Loading -> Unit
            }
        }
    }

    fun openConversation(conversationId: String) {
        messageJob?.cancel()
        messageJob = chatRepository.observeMessages(conversationId).onEach { result ->
            _state.update { current ->
                when (result) {
                    is Resource.Success -> current.copy(messages = result.data, errorMessage = null)
                    is Resource.Error -> current.copy(errorMessage = result.message)
                    Resource.Loading -> current
                }
            }
        }.launchIn(viewModelScope)
        viewModelScope.launch {
            when (val result = chatRepository.markRead(conversationId)) {
                is Resource.Error -> _state.update { it.copy(errorMessage = result.message) }
                else -> Unit
            }
        }
    }

    fun sendMessage(conversationId: String, text: String, onSent: () -> Unit = {}) {
        if (_state.value.userRole == "STUDENT" && !_state.value.hasActivePremium) {
            _state.update { it.copy(premiumRequired = true) }
            return
        }
        val message = text.trim()
        if (message.isEmpty()) return

        viewModelScope.launch {
            _state.update { it.copy(isSending = true, errorMessage = null) }
            when (val result = chatRepository.sendMessage(conversationId, message)) {
                is Resource.Success -> {
                    _state.update { it.copy(isSending = false) }
                    onSent()
                }
                is Resource.Error -> {
                    if (result.throwable is FirebaseFunctionsException &&
                        result.throwable.code == FirebaseFunctionsException.Code.PERMISSION_DENIED &&
                        (_state.value.userRole == "STUDENT" ||
                            result.message.contains("Premium", ignoreCase = true))
                    ) {
                        _state.update { it.copy(isSending = false, premiumRequired = true) }
                    } else {
                        _state.update { it.copy(isSending = false, errorMessage = result.message) }
                    }
                }
                Resource.Loading -> Unit
            }
        }
    }

    fun dismissPremiumPrompt() {
        _state.update { it.copy(premiumRequired = false) }
    }
}

class ChatViewModelFactory(
    private val chatRepository: ChatRepository,
    private val authRepository: AuthRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ChatViewModel::class.java)) {
            return ChatViewModel(chatRepository, authRepository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
