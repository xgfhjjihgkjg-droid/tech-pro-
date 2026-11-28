package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ChatRepository
import com.example.data.DirectoryUser
import com.example.data.FeedMessage
import com.example.data.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MessageListViewModel(
    private val repository: ChatRepository,
    private val currentUserId: String,
    private val fallbackSenderName: String,
    private val fallbackSenderPhotoUrl: String?
) : ViewModel() {

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _manualRefreshOverride = MutableStateFlow<List<FeedMessage>?>(null)

    val myProfile: StateFlow<DirectoryUser?> = repository.observeDirectoryUser(currentUserId)
        .catch { error ->
            unwrapFirestoreOrThrow(error)
            emit(null)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = null
        )

    val messagesState: StateFlow<UiState<List<FeedMessage>>> = repository.observeFeedMessages()
        .map<List<FeedMessage>, UiState<List<FeedMessage>>> { list ->
            _manualRefreshOverride.value = null
            UiState.Success(list)
        }
        .catch { error ->
            val root = unwrapFirestoreOrThrow(error)
            emit(UiState.Error(root.message ?: "Failed to load messages from Firestore"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = UiState.Loading
        )

    fun refreshMessages() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            repository.refreshFeedMessagesFromServer()
                .onSuccess { fresh ->
                    _manualRefreshOverride.value = fresh
                }
                .onFailure { err ->
                    _errorMessage.value = err.message ?: "Failed to refresh messages"
                }
            _isRefreshing.value = false
        }
    }

    val refreshedMessagesOverride: StateFlow<List<FeedMessage>?> = _manualRefreshOverride.asStateFlow()

    fun sendTextMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || _isSending.value) return
        if (clean.length > 1000) {
            _errorMessage.value = "Message cannot exceed 1000 characters."
            return
        }
        viewModelScope.launch {
            _isSending.value = true
            val profile = myProfile.value
            val senderName = profile?.displayName?.ifBlank { null }
                ?: fallbackSenderName.ifBlank { "ToKer User" }
            val senderPhoto = profile?.photoUrl ?: fallbackSenderPhotoUrl
            repository.sendFeedMessage(
                senderName = senderName,
                senderPhotoUrl = senderPhoto,
                text = clean
            ).onFailure { err ->
                _errorMessage.value = err.message ?: "Failed to send message"
            }
            _isSending.value = false
        }
    }

    fun deleteMessage(messageId: String) {
        viewModelScope.launch {
            repository.deleteFeedMessage(messageId)
                .onFailure { err ->
                    _errorMessage.value = err.message ?: "Failed to delete message"
                }
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    private fun unwrapFirestoreOrThrow(error: Throwable): Throwable {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        return firestoreError ?: error
    }
}
