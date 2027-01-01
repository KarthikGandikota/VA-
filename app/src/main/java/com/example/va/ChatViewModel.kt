package com.example.va

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.va.agent.AgentEvent
import com.example.va.agent.AgentPlanner
import com.example.va.agent.AgentRuntime
import com.example.va.agent.DeviceTools
import com.example.va.agent.HeuristicPlanner
import com.example.va.agent.IntentRouter
import com.example.va.agent.TaskManager
import com.example.va.agent.TaskState
import com.example.va.agent.ToolExecutor
import com.example.va.agent.ToolRegistry
import com.example.va.device.AndroidDeviceController
import com.example.va.mcp.LocalControlServer
import com.example.va.memory.ConversationRepository
import com.example.va.memory.ExecutionHistoryRepository
import com.example.va.memory.TaskRepository
import com.example.va.memory.VaDatabase
import com.example.va.perception.ScreenClassifier
import com.example.va.security.TokenStore
import com.example.va.skills.SkillRegistry
import com.example.va.llm.ChatMessage
import com.example.va.llm.LocalLlm
import com.example.va.llm.ModelRepository
import com.example.va.llm.Role
import com.example.va.speech.LocalStt
import com.example.va.speech.LocalTts
import com.example.va.speech.MicRecorder
import com.example.va.speech.SpeechModels
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChatUiState(
    val modelName: String? = null,
    val isModelLoaded: Boolean = false,
    val isImporting: Boolean = false,
    val importProgress: Float? = null,
    val status: String = "Choose a GGUF model to chat offline.",
    val messages: List<ChatMessage> = emptyList(),
    val isGenerating: Boolean = false,
    val error: String? = null,
    val discoveredModels: List<File> = emptyList(),
    val sttReady: Boolean = false,
    val ttsReady: Boolean = false,
    val isRecording: Boolean = false,
    val isTranscribing: Boolean = false,
    val isSpeaking: Boolean = false,
    val speakReplies: Boolean = true,
    val agentMode: Boolean = false,
    val agentState: String = TaskState.IDLE.name,
    val agentSteps: List<String> = emptyList(),
    val taskHistory: List<String> = emptyList(),
    val accessibilityEnabled: Boolean = false,
    val showTaskHistory: Boolean = false,
    val showDashboard: Boolean = false,
    val deviceSummary: String = "",
    val uiTreeText: String = "",
    val screenKind: String = "",
    val screenshotPath: String? = null,
    val failureLog: List<String> = emptyList(),
    val installedApps: List<String> = emptyList(),
    val controlServerRunning: Boolean = false,
    val controlPort: Int = LocalControlServer.DEFAULT_PORT,
    val controlTokenHint: String = "",
    val pendingConfirmation: String? = null,
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val models = ModelRepository(application)
    private val llm = LocalLlm()
    private val stt = LocalStt()
    private val tts = LocalTts()
    private val mic = MicRecorder()
    private val device = AndroidDeviceController(application)
    private val tasks = TaskManager(application)
    private val executorHolder = arrayOfNulls<ToolExecutor>(1)
    private val registry = ToolRegistry(
        DeviceTools.all(
            device = device,
            tasks = tasks,
            cancelHook = { runtimeCancel() },
        ),
    )
    private val executor = ToolExecutor(
        registry = registry,
        confirmationGranted = { confirmationGranted },
    ).also { executorHolder[0] = it }
    private val runtime = AgentRuntime(
        device = device,
        registry = registry,
        executor = executor,
        planner = AgentPlanner(llm, registry, HeuristicPlanner(device)),
        tasks = tasks,
    )
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val database = VaDatabase.create(application)
    private val conversations = ConversationRepository(database.conversations())
    private val taskRepo = TaskRepository(database.tasks())
    private val historyRepo = ExecutionHistoryRepository(database.history())
    private val tokens = TokenStore(application)
    private val controlServer = LocalControlServer(registry, executor, tokens)
    private val skills = SkillRegistry()
    private var confirmationGranted = false
    private var generateJob: Job? = null
    private var speakJob: Job? = null

    private fun runtimeCancel() {
        runtime.cancel()
    }

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    init {
        val discovered = models.discoverModels()
        val saved = models.savedModel()
        _uiState.update {
            it.copy(
                discoveredModels = discovered,
                modelName = models.savedDisplayName() ?: saved?.name,
                agentMode = prefs.getBoolean(KEY_AGENT_MODE, false),
                taskHistory = tasks.historyLines(),
                accessibilityEnabled = device.accessibilityEnabled,
            )
        }
        val autoLoad = saved ?: discovered.singleOrNull()
        if (autoLoad != null) {
            loadFile(autoLoad, models.savedDisplayName() ?: autoLoad.name)
        }
        loadSpeechModels()
    }

    fun importModel(uri: Uri) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isImporting = true,
                    importProgress = 0f,
                    error = null,
                    status = "Copying model onto the phone…",
                )
            }
            try {
                val file = withContext(Dispatchers.IO) {
                    models.copyFromUri(uri) { progress ->
                        _uiState.update { state ->
                            state.copy(importProgress = progress.fraction)
                        }
                    }
                }
                loadFile(file, models.savedDisplayName() ?: file.name)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        importProgress = null,
                        error = error.message ?: "Could not import the model.",
                        status = "Choose a GGUF model to chat offline.",
                    )
                }
            }
        }
    }

    fun loadDiscovered(file: File) {
        models.remember(file)
        loadFile(file, file.name)
    }

    fun send(text: String) {
        val prompt = text.trim()
        if (prompt.isEmpty() || _uiState.value.isGenerating) return
        refreshDeviceStatus()
        if (IntentRouter.shouldUseAgent(prompt, _uiState.value.agentMode)) {
            runAgent(prompt)
        } else {
            if (!llm.isLoaded) return
            runChat(prompt)
        }
    }

    fun stop() {
        runtime.cancel()
        generateJob?.cancel()
        generateJob = null
        speakJob?.cancel()
        tts.stopPlayback()
        _uiState.update { it.copy(isGenerating = false, isSpeaking = false) }
    }

    fun emergencyStop() {
        stop()
        controlServer.stop()
        _uiState.update { it.copy(controlServerRunning = false, status = "Emergency stop.") }
    }

    fun toggleDashboard() {
        _uiState.update { it.copy(showDashboard = !it.showDashboard, showTaskHistory = false) }
        refreshInspector()
    }

    fun confirmSensitiveAction() {
        confirmationGranted = true
        val pending = _uiState.value.pendingConfirmation
        _uiState.update { it.copy(pendingConfirmation = null) }
        if (!pending.isNullOrBlank()) send(pending)
        confirmationGranted = false
    }

    fun toggleControlServer() {
        if (controlServer.isRunning) {
            controlServer.stop()
            _uiState.update { it.copy(controlServerRunning = false) }
        } else {
            controlServer.start()
            _uiState.update {
                it.copy(
                    controlServerRunning = true,
                    controlPort = controlServer.boundPort,
                    controlTokenHint = tokens.controlToken(),
                )
            }
        }
    }

    fun clearMemory() {
        viewModelScope.launch(Dispatchers.IO) {
            conversations.clear()
            taskRepo.clear()
            historyRepo.clear()
        }
    }

    fun refreshInspector() {
        viewModelScope.launch {
            val info = device.deviceInfo()
            val tree = device.getUiTree().getOrNull()
            val shot = if (device.accessibilityEnabled) device.captureScreen().getOrNull() else null
            val classification = tree?.let { ScreenClassifier.classify(it) }
            _uiState.update {
                it.copy(
                    deviceSummary = "${info.manufacturer} ${info.model} · Android ${info.androidVersion} · ${info.widthPx}x${info.heightPx} · ${info.orientation}",
                    uiTreeText = tree?.compactText(24).orEmpty(),
                    screenKind = classification?.kind.orEmpty(),
                    screenshotPath = shot?.path,
                    installedApps = device.listLaunchableApps().map { app -> "${app.label} (${app.packageName})" },
                    accessibilityEnabled = device.accessibilityEnabled,
                    taskHistory = tasks.historyLines(),
                )
            }
        }
    }

    fun toggleSpeakReplies() {
        _uiState.update { it.copy(speakReplies = !it.speakReplies) }
        if (!_uiState.value.speakReplies) {
            tts.stopPlayback()
            _uiState.update { it.copy(isSpeaking = false) }
        }
    }

    fun toggleAgentMode() {
        val enabled = !_uiState.value.agentMode
        prefs.edit().putBoolean(KEY_AGENT_MODE, enabled).apply()
        _uiState.update {
            it.copy(
                agentMode = enabled,
                status = statusLine(it.copy(agentMode = enabled)),
            )
        }
        refreshDeviceStatus()
    }

    fun toggleTaskHistory() {
        _uiState.update {
            it.copy(
                showTaskHistory = !it.showTaskHistory,
                taskHistory = tasks.historyLines(),
            )
        }
    }

    fun refreshDeviceStatus() {
        _uiState.update {
            it.copy(
                accessibilityEnabled = device.accessibilityEnabled,
                taskHistory = tasks.historyLines(),
            )
        }
    }

    fun toggleMic() {
        if (_uiState.value.isRecording) {
            finishRecording()
        } else {
            startRecording()
        }
    }

    override fun onCleared() {
        generateJob?.cancel()
        speakJob?.cancel()
        if (mic.isRecording) {
            runCatching { mic.stop() }
        }
        llm.close()
        stt.close()
        tts.close()
        controlServer.stop()
        super.onCleared()
    }

    private fun runChat(prompt: String) {
        val userMessage = ChatMessage(Role.User, prompt)
        val history = _uiState.value.messages + userMessage
        _uiState.update {
            it.copy(
                messages = history + ChatMessage(Role.Assistant, ""),
                isGenerating = true,
                error = null,
                agentSteps = emptyList(),
            )
        }
        tts.stopPlayback()

        generateJob?.cancel()
        generateJob = viewModelScope.launch {
            try {
                llm.generate(history).collect { token ->
                    _uiState.update { state ->
                        val messages = state.messages.toMutableList()
                        if (messages.isEmpty()) return@update state
                        val last = messages.last()
                        messages[messages.lastIndex] = last.copy(content = last.content + token)
                        state.copy(messages = messages)
                    }
                }
                val reply = _uiState.value.messages.lastOrNull()?.content.orEmpty()
                if (_uiState.value.speakReplies) {
                    speak(reply)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(error = error.message ?: "Generation failed.")
                }
            } finally {
                _uiState.update { it.copy(isGenerating = false) }
            }
        }
    }

    private fun runAgent(prompt: String) {
        val userMessage = ChatMessage(Role.User, prompt)
        _uiState.update {
            it.copy(
                messages = it.messages + userMessage + ChatMessage(Role.Assistant, "Working on it…"),
                isGenerating = true,
                error = null,
                agentSteps = emptyList(),
                agentState = TaskState.PLANNING.name,
            )
        }
        tts.stopPlayback()
        generateJob?.cancel()
        generateJob = viewModelScope.launch {
            try {
                runtime.run(prompt).collect { event ->
                    when (event) {
                        is AgentEvent.StateChanged -> {
                            _uiState.update {
                                it.copy(
                                    agentState = event.state.name,
                                    status = "Agent • ${event.state.name.lowercase()} • ${event.detail}",
                                )
                            }
                        }
                        is AgentEvent.PlanReady -> {
                            val planLine = event.plan.steps.joinToString(" → ") { it.tool }
                            appendAgentStep("Plan (${event.plan.source}): $planLine")
                        }
                        is AgentEvent.StepFinished -> {
                            appendAgentStep(event.step.result.compact())
                        }
                        is AgentEvent.Finished -> {
                            val summary = event.task.summary.ifBlank {
                                if (event.task.state == TaskState.COMPLETED) "Done." else "The task failed."
                            }
                            _uiState.update { state ->
                                val messages = state.messages.toMutableList()
                                if (messages.isNotEmpty() && messages.last().role == Role.Assistant) {
                                    messages[messages.lastIndex] = ChatMessage(Role.Assistant, summary)
                                }
                                state.copy(
                                    messages = messages,
                                    agentState = event.task.state.name,
                                    taskHistory = tasks.historyLines(),
                                    status = statusLine(state.copy(agentState = event.task.state.name)),
                                    error = if (event.task.state == TaskState.FAILED) summary else null,
                                )
                            }
                            persistTask(event)
                            if (event.task.state == TaskState.WAITING_FOR_USER) {
                                _uiState.update { it.copy(pendingConfirmation = prompt) }
                            }
                            if (_uiState.value.speakReplies) {
                                speak(summary)
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(error = error.message ?: "Agent task failed.")
                }
            } finally {
                _uiState.update { it.copy(isGenerating = false) }
                refreshDeviceStatus()
            }
        }
    }

    private fun appendAgentStep(line: String) {
        _uiState.update { state ->
            val failures = if (line.contains("[error]")) state.failureLog + line else state.failureLog
            state.copy(agentSteps = state.agentSteps + line, failureLog = failures)
        }
    }

    private fun persistTask(event: AgentEvent.Finished) {
        viewModelScope.launch(Dispatchers.IO) {
            conversations.append("user", event.task.instruction)
            conversations.append("assistant", event.task.summary)
            taskRepo.upsert(
                id = event.task.id,
                instruction = event.task.instruction,
                state = event.task.state.name,
                summary = event.task.summary,
                startedAtMs = event.task.startedAtMs,
                finishedAtMs = event.task.finishedAtMs,
            )
            event.task.steps.forEach { step ->
                historyRepo.record(
                    taskId = event.task.id,
                    stepIndex = step.index,
                    tool = step.call.tool,
                    ok = step.result.ok,
                    summary = step.result.compact(),
                    failureClass = if (step.result.ok) null else com.example.va.agent.FailureClass.classify(step.result.error).name,
                )
            }
        }
    }

    private fun startRecording() {
        if (!_uiState.value.sttReady || _uiState.value.isGenerating || _uiState.value.isTranscribing) {
            _uiState.update { it.copy(error = "Speech-to-text is not ready yet.") }
            return
        }
        tts.stopPlayback()
        try {
            mic.start()
            _uiState.update { it.copy(isRecording = true, error = null) }
        } catch (error: Throwable) {
            _uiState.update { it.copy(error = error.message ?: "Could not start the microphone.") }
        }
    }

    private fun finishRecording() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRecording = false, isTranscribing = true) }
            try {
                val samples = withContext(Dispatchers.IO) { mic.stop() }
                val text = withContext(Dispatchers.IO) { stt.transcribe(samples) }
                _uiState.update { it.copy(isTranscribing = false) }
                if (text.isBlank()) {
                    _uiState.update { it.copy(error = "Didn't catch that. Try again a bit louder.") }
                } else {
                    send(text)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(
                        isTranscribing = false,
                        error = error.message ?: "Speech recognition failed.",
                    )
                }
            }
        }
    }

    private fun speak(text: String) {
        if (!tts.isLoaded || text.isBlank()) return
        speakJob?.cancel()
        speakJob = viewModelScope.launch {
            _uiState.update { it.copy(isSpeaking = true) }
            try {
                withContext(Dispatchers.IO) { tts.speak(text) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _uiState.update { it.copy(error = error.message ?: "Speech playback failed.") }
            } finally {
                _uiState.update { it.copy(isSpeaking = false) }
            }
        }
    }

    private fun loadSpeechModels() {
        viewModelScope.launch {
            val whisper = SpeechModels.findWhisper(getApplication())
            val piper = SpeechModels.findPiper(getApplication())
            try {
                if (whisper != null) {
                    withContext(Dispatchers.IO) { stt.load(whisper) }
                }
                if (piper != null) {
                    withContext(Dispatchers.IO) { tts.load(piper) }
                }
                _uiState.update { state ->
                    val next = state.copy(
                        sttReady = stt.isLoaded,
                        ttsReady = tts.isLoaded,
                    )
                    next.copy(status = statusLine(next))
                }
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(error = error.message ?: "Could not load speech models.")
                }
            }
        }
    }

    private fun loadFile(file: File, displayName: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isImporting = true,
                    status = "Loading $displayName into memory…",
                    error = null,
                    modelName = displayName,
                )
            }
            try {
                withContext(Dispatchers.IO) {
                    llm.load(file.absolutePath)
                }
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        importProgress = null,
                        isModelLoaded = true,
                        modelName = displayName,
                        status = statusLine(it.copy(isModelLoaded = true, modelName = displayName)),
                        messages = emptyList(),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                llm.close()
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        importProgress = null,
                        isModelLoaded = false,
                        error = error.message ?: "Could not load the model.",
                        status = "Choose a GGUF model to chat offline.",
                    )
                }
            }
        }
    }

    private fun statusLine(state: ChatUiState): String {
        val parts = buildList {
            add("Offline")
            state.modelName?.let { add(it) }
            if (state.sttReady) add("STT")
            if (state.ttsReady) add("TTS")
            if (state.agentMode) add("Agent")
        }
        return parts.joinToString(" • ")
    }

    companion object {
        private const val PREFS_NAME = "va_agent"
        private const val KEY_AGENT_MODE = "agent_mode"
    }
}
