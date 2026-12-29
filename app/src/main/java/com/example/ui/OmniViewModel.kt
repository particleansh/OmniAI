package com.example.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AiPersona
import com.example.data.ConversationRecord
import com.example.data.GeminiModelOption
import com.example.data.OmniAiEngine
import com.example.data.OmniCloudRepository
import com.example.data.SavedPromptRecord
import com.example.data.StudioResult
import com.example.data.StudioToolType
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

private const val VM_TAG = "OmniViewModel"

sealed interface CloudListState<out T> {
    data object Loading : CloudListState<Nothing>
    data class Success<T>(val items: List<T>) : CloudListState<T>
    data class Error(val message: String) : CloudListState<Nothing>
}

data class ChatTurnUi(
    val id: String = UUID.randomUUID().toString(),
    val role: String,
    val text: String,
    val modelUsed: String? = null,
    val attachmentBitmap: Bitmap? = null,
    val hasAttachmentFlag: Boolean = false,
    val isStreaming: Boolean = false,
    val isError: Boolean = false,
)

data class ChatScreenState(
    val conversationId: String? = null,
    val conversationTitle: String = "New Chat",
    val selectedModel: GeminiModelOption = GeminiModelOption.HYDROGEN,
    val selectedPersona: AiPersona = AiPersona.GENERAL,
    val customSystemInstruction: String? = null,
    val customPersonaLabel: String? = null,
    val messages: List<ChatTurnUi> = emptyList(),
    val pendingImage: Bitmap? = null,
    val isGenerating: Boolean = false,
    val statusNote: String? = null,
) {
    val activePersonaName: String
        get() = customPersonaLabel ?: selectedPersona.title

    val activeSystemInstruction: String
        get() = customSystemInstruction?.takeIf { it.isNotBlank() } ?: selectedPersona.systemInstruction
}

sealed interface VisionPhase {
    data object Idle : VisionPhase
    data object Loading : VisionPhase
    data class Streaming(val text: String, val modelUsed: String) : VisionPhase
    data class Success(val text: String, val modelUsed: String) : VisionPhase
    data class Error(val message: String) : VisionPhase
}

data class VisionScreenState(
    val selectedBitmap: Bitmap? = null,
    val promptText: String = "Explain everything important in this image clearly with key details and takeaways.",
    val phase: VisionPhase = VisionPhase.Idle,
)

sealed interface StudioPhase {
    data object Idle : StudioPhase
    data object Loading : StudioPhase
    data class Success(val result: StudioResult, val modelUsed: String) : StudioPhase
    data class Error(val message: String) : StudioPhase
}

data class StudioScreenState(
    val activeTool: StudioToolType? = null,
    val inputText: String = "",
    val selectedOption: String = "",
    val phase: StudioPhase = StudioPhase.Idle,
    val quizSelections: Map<Int, Int> = emptyMap(),
)

class OmniViewModel(
    val userId: String,
    private val aiEngine: OmniAiEngine,
    private val cloudRepository: OmniCloudRepository,
) : ViewModel() {

    val conversationsState: StateFlow<CloudListState<ConversationRecord>> =
        cloudRepository.observeConversations(userId)
            .map<List<ConversationRecord>, CloudListState<ConversationRecord>> { CloudListState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                emit(CloudListState.Error(root.localizedMessage ?: "Failed to load chat history."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = CloudListState.Loading,
            )

    val savedPromptsState: StateFlow<CloudListState<SavedPromptRecord>> =
        cloudRepository.observePrompts(userId)
            .map<List<SavedPromptRecord>, CloudListState<SavedPromptRecord>> { CloudListState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                emit(CloudListState.Error(root.localizedMessage ?: "Failed to load saved prompts."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = CloudListState.Loading,
            )

    private val _chatState = MutableStateFlow(ChatScreenState())
    val chatState: StateFlow<ChatScreenState> = _chatState.asStateFlow()

    private val _visionState = MutableStateFlow(VisionScreenState())
    val visionState: StateFlow<VisionScreenState> = _visionState.asStateFlow()

    private val _studioState = MutableStateFlow(StudioScreenState())
    val studioState: StateFlow<StudioScreenState> = _studioState.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private var activeChatJob: Job? = null
    private var activeVisionJob: Job? = null
    private var activeStudioJob: Job? = null

    fun selectModel(model: GeminiModelOption) {
        _chatState.update { it.copy(selectedModel = model) }
    }

    fun selectPersona(persona: AiPersona) {
        _chatState.update {
            it.copy(
                selectedPersona = persona,
                customSystemInstruction = null,
                customPersonaLabel = null,
            )
        }
    }

    fun setPendingChatImage(bitmap: Bitmap?) {
        _chatState.update { it.copy(pendingImage = bitmap) }
    }

    fun startNewChat() {
        activeChatJob?.cancel()
        _chatState.update {
            ChatScreenState(
                selectedModel = it.selectedModel,
                selectedPersona = it.selectedPersona,
            )
        }
    }

    fun clearStatusNote() {
        _chatState.update { it.copy(statusNote = null) }
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun sendChatMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        val imageToSend = _chatState.value.pendingImage
        if (prompt.isEmpty() && imageToSend == null) return
        if (_chatState.value.isGenerating) return

        val effectivePrompt = prompt.ifEmpty { "Analyze this image and explain key details." }
        val currentSnapshot = _chatState.value
        val modelHistory: List<Content> = currentSnapshot.messages
            .filter { !it.isError && it.text.isNotBlank() }
            .takeLast(20)
            .map { turn ->
                content(role = if (turn.role == "model") "model" else "user") {
                    text(turn.text)
                }
            }

        val userTurn = ChatTurnUi(
            role = "user",
            text = effectivePrompt,
            attachmentBitmap = imageToSend,
            hasAttachmentFlag = imageToSend != null,
        )
        val placeholderId = UUID.randomUUID().toString()
        val modelPlaceholder = ChatTurnUi(
            id = placeholderId,
            role = "model",
            text = "",
            modelUsed = currentSnapshot.selectedModel.modelId,
            isStreaming = true,
        )

        _chatState.update {
            it.copy(
                messages = it.messages + userTurn + modelPlaceholder,
                pendingImage = null,
                isGenerating = true,
                statusNote = null,
                conversationTitle = if (it.conversationId == null && it.messages.isEmpty()) {
                    effectivePrompt.take(56)
                } else {
                    it.conversationTitle
                },
            )
        }

        activeChatJob?.cancel()
        activeChatJob = viewModelScope.launch {
            var activeConvId = currentSnapshot.conversationId
            try {
                if (activeConvId == null) {
                    val created = cloudRepository.createConversation(
                        title = effectivePrompt.take(56),
                        modelName = currentSnapshot.selectedModel.modelId,
                        personaName = currentSnapshot.activePersonaName,
                        firstPreview = effectivePrompt.take(180),
                    )
                    created.onSuccess { newId ->
                        activeConvId = newId
                        _chatState.update { it.copy(conversationId = newId) }
                    }.onFailure { err ->
                        Log.w(VM_TAG, "Cloud conversation create skipped: ${err.message}")
                    }
                }

                activeConvId?.let { convId ->
                    cloudRepository.appendMessage(
                        conversationId = convId,
                        role = "user",
                        text = effectivePrompt,
                        modelUsed = null,
                        hasAttachment = imageToSend != null,
                    )
                }

                val outcome = aiEngine.streamChatTurn(
                    selectedModel = currentSnapshot.selectedModel,
                    systemInstruction = currentSnapshot.activeSystemInstruction,
                    history = modelHistory,
                    userPrompt = effectivePrompt,
                    imageBitmap = imageToSend,
                    onDelta = { accumulated, activeModelId ->
                        _chatState.update { state ->
                            state.copy(
                                messages = state.messages.map { msg ->
                                    if (msg.id == placeholderId) {
                                        msg.copy(
                                            text = accumulated,
                                            modelUsed = activeModelId,
                                            isStreaming = true,
                                        )
                                    } else {
                                        msg
                                    }
                                }
                            )
                        }
                    },
                )

                val finalReply = outcome.text.trim()
                if (finalReply.isEmpty()) {
                    updatePlaceholderError(placeholderId, "Model returned an empty response. Please try again.")
                    return@launch
                }

                _chatState.update { state ->
                    state.copy(
                        isGenerating = false,
                        messages = state.messages.map { msg ->
                            if (msg.id == placeholderId) {
                                msg.copy(
                                    text = finalReply,
                                    modelUsed = outcome.modelUsed,
                                    isStreaming = false,
                                    isError = false,
                                )
                            } else {
                                msg
                            }
                        },
                        statusNote = if (outcome.modelUsed != currentSnapshot.selectedModel.modelId) {
                            "Auto-switched to ${outcome.modelUsed} for faster reply"
                        } else {
                            null
                        },
                    )
                }

                activeConvId?.let { convId ->
                    cloudRepository.appendMessage(
                        conversationId = convId,
                        role = "model",
                        text = finalReply,
                        modelUsed = outcome.modelUsed,
                        hasAttachment = false,
                    )
                    val totalCount = _chatState.value.messages.count { !it.isError }.toLong()
                    cloudRepository.updateConversationMeta(
                        conversationId = convId,
                        modelName = outcome.modelUsed,
                        personaName = _chatState.value.activePersonaName,
                        lastPreview = finalReply.take(180),
                        messageCount = totalCount,
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(VM_TAG, "Chat generation timed out", e)
                updatePlaceholderError(placeholderId, "Request timed out. Please check your connection and try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Chat generation failed", e)
                updatePlaceholderError(
                    placeholderId,
                    e.localizedMessage ?: "Failed to generate a response.",
                )
            }
        }
    }

    private fun updatePlaceholderError(placeholderId: String, message: String) {
        _chatState.update { state ->
            state.copy(
                isGenerating = false,
                messages = state.messages.map { msg ->
                    if (msg.id == placeholderId) {
                        msg.copy(
                            text = message,
                            isStreaming = false,
                            isError = true,
                        )
                    } else {
                        msg
                    }
                },
            )
        }
    }

    fun loadConversation(record: ConversationRecord, onLoaded: () -> Unit) {
        viewModelScope.launch {
            activeChatJob?.cancel()
            val result = cloudRepository.loadMessages(record.id)
            result.onSuccess { records ->
                val matchedModel = GeminiModelOption.entries.firstOrNull {
                    it.modelId == record.modelName
                } ?: GeminiModelOption.HYDROGEN
                val matchedPersona = AiPersona.entries.firstOrNull {
                    it.title == record.personaName
                } ?: AiPersona.GENERAL
                _chatState.value = ChatScreenState(
                    conversationId = record.id,
                    conversationTitle = record.title,
                    selectedModel = matchedModel,
                    selectedPersona = matchedPersona,
                    messages = records.map { rec ->
                        ChatTurnUi(
                            id = rec.id.ifBlank { UUID.randomUUID().toString() },
                            role = rec.role,
                            text = rec.text,
                            modelUsed = rec.modelUsed,
                            hasAttachmentFlag = rec.hasAttachment,
                        )
                    },
                )
                onLoaded()
            }.onFailure { err ->
                _toastMessage.value = err.localizedMessage ?: "Could not load conversation."
            }
        }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            val res = cloudRepository.deleteConversation(conversationId)
            res.onSuccess {
                if (_chatState.value.conversationId == conversationId) {
                    startNewChat()
                }
                _toastMessage.value = "Conversation deleted from cloud."
            }.onFailure { err ->
                _toastMessage.value = err.localizedMessage ?: "Failed to delete conversation."
            }
        }
    }

    fun applyPromptToChat(prompt: SavedPromptRecord, onReady: () -> Unit) {
        activeChatJob?.cancel()
        _chatState.update {
            ChatScreenState(
                selectedModel = it.selectedModel,
                selectedPersona = it.selectedPersona,
                customSystemInstruction = prompt.systemInstruction,
                customPersonaLabel = if (!prompt.systemInstruction.isNullOrBlank()) prompt.title else null,
            )
        }
        onReady()
        sendChatMessage(prompt.promptText)
    }

    // --- Vision Lab ---

    fun setVisionBitmap(bitmap: Bitmap?) {
        _visionState.update {
            it.copy(
                selectedBitmap = bitmap,
                phase = VisionPhase.Idle,
            )
        }
    }

    fun setVisionPrompt(text: String) {
        _visionState.update { it.copy(promptText = text) }
    }

    fun analyzeVisionImage() {
        val snapshot = _visionState.value
        val bitmap = snapshot.selectedBitmap ?: run {
            _toastMessage.value = "Please pick a photo or screenshot first."
            return
        }
        val prompt = snapshot.promptText.trim().ifEmpty {
            "Explain everything important in this image clearly."
        }
        val selectedModel = _chatState.value.selectedModel

        activeVisionJob?.cancel()
        _visionState.update { it.copy(phase = VisionPhase.Loading) }
        activeVisionJob = viewModelScope.launch {
            try {
                val outcome = aiEngine.streamVisionAnalysis(
                    selectedModel = selectedModel,
                    bitmap = bitmap,
                    prompt = prompt,
                    onDelta = { accumulated, activeModelId ->
                        _visionState.update {
                            it.copy(phase = VisionPhase.Streaming(accumulated, activeModelId))
                        }
                    },
                )
                if (outcome.text.isBlank()) {
                    _visionState.update {
                        it.copy(phase = VisionPhase.Error("Model returned an empty analysis."))
                    }
                } else {
                    _visionState.update {
                        it.copy(phase = VisionPhase.Success(outcome.text.trim(), outcome.modelUsed))
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(VM_TAG, "Vision analysis timed out", e)
                _visionState.update {
                    it.copy(phase = VisionPhase.Error("Vision analysis timed out. Please try again."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Vision analysis failed", e)
                _visionState.update {
                    it.copy(phase = VisionPhase.Error(e.localizedMessage ?: "Vision analysis failed."))
                }
            }
        }
    }

    // --- Structured AI Studio ---

    fun openStudioTool(tool: StudioToolType) {
        activeStudioJob?.cancel()
        _studioState.value = StudioScreenState(
            activeTool = tool,
            selectedOption = tool.options.firstOrNull().orEmpty(),
        )
    }

    fun closeStudioTool() {
        activeStudioJob?.cancel()
        _studioState.value = StudioScreenState()
    }

    fun updateStudioInput(text: String) {
        _studioState.update { it.copy(inputText = text) }
    }

    fun selectStudioOption(option: String) {
        _studioState.update { it.copy(selectedOption = option) }
    }

    fun selectQuizAnswer(questionIndex: Int, optionIndex: Int) {
        _studioState.update { state ->
            state.copy(quizSelections = state.quizSelections + (questionIndex to optionIndex))
        }
    }

    fun runActiveStudioTool() {
        val snapshot = _studioState.value
        val tool = snapshot.activeTool ?: return
        val input = snapshot.inputText.trim()
        if (input.isEmpty()) {
            _toastMessage.value = "Enter a topic or text first."
            return
        }
        val selectedModel = _chatState.value.selectedModel

        activeStudioJob?.cancel()
        _studioState.update { it.copy(phase = StudioPhase.Loading, quizSelections = emptyMap()) }
        activeStudioJob = viewModelScope.launch {
            try {
                val (result, modelUsed) = aiEngine.runStudioTool(
                    tool = tool,
                    input = input,
                    option = snapshot.selectedOption.ifEmpty { tool.options.first() },
                    selectedModel = selectedModel,
                )
                _studioState.update {
                    it.copy(phase = StudioPhase.Success(result, modelUsed))
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(VM_TAG, "Studio generation timed out", e)
                _studioState.update {
                    it.copy(phase = StudioPhase.Error("Generation timed out. Please try again."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Studio generation failed", e)
                _studioState.update {
                    it.copy(phase = StudioPhase.Error(e.localizedMessage ?: "Failed to generate structured result."))
                }
            }
        }
    }

    // --- Saved Prompts CRUD ---

    fun saveCustomPrompt(
        title: String,
        promptText: String,
        category: String,
        systemInstruction: String,
    ) {
        viewModelScope.launch {
            val res = cloudRepository.savePrompt(
                title = title,
                promptText = promptText,
                category = category,
                systemInstruction = systemInstruction.ifBlank { null },
            )
            res.onSuccess {
                _toastMessage.value = "Prompt saved to your Google cloud library."
            }.onFailure { err ->
                _toastMessage.value = err.localizedMessage ?: "Failed to save prompt."
            }
        }
    }

    fun deleteSavedPrompt(promptId: String) {
        viewModelScope.launch {
            val res = cloudRepository.deletePrompt(promptId)
            res.onSuccess {
                _toastMessage.value = "Prompt removed."
            }.onFailure { err ->
                _toastMessage.value = err.localizedMessage ?: "Failed to delete prompt."
            }
        }
    }
}
