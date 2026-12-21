package com.skydroid.app.session

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.skydroid.app.accessibility.SkydroidAccessibilityService
import com.skydroid.app.audio.AndroidSpeechRecognizerAdapter
import com.skydroid.app.audio.MicCapture
import com.skydroid.app.catalog.ActionCatalog
import com.skydroid.app.security.KeystoreSecretStore
import com.skydroid.app.service.OverlayPillController
import com.skydroid.app.service.SkydroidForegroundService
import com.skydroid.agentloop.AgentLoop
import com.skydroid.agentloop.AgentLoopConfig
import com.skydroid.agentloop.TaskMetrics
import com.skydroid.offline.NeedleEngine
import com.skydroid.offline.OfflineModelManager
import com.skydroid.offline.OfflinePack
import com.skydroid.offline.WhistleSpeechRecognizer
import com.skydroid.protocol.AgentPhase
import com.skydroid.protocol.SpeechEvent
import com.skydroid.protocol.SpeechRecognizing
import com.skydroid.speech.OpenRouterSpeechRecognizer
import com.skydroid.speech.SonioxSpeechRecognizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SessionUiState(
    val appearanceMode: AppearanceMode = AppearanceMode.LIGHT,
    val onboardingCompleted: Boolean = false,
    val isRunning: Boolean = false,
    val isStarting: Boolean = false,
    val phase: AgentPhase = AgentPhase.LISTENING,
    val label: String = "Idle",
    val heard: String = "",
    val countdown: Int? = null,
    val utterances: List<String> = emptyList(),
    val problem: String = "",
    val level: Float = 0f,
    val engineMode: EngineMode = EngineMode.NEEDLE3_OFFLINE,
    val apiBackend: ApiBackend = ApiBackend.OPEN_ROUTER_AUTO,
    val openRouterModelId: String = "",
    val voiceChoice: VoiceChoice = VoiceChoice.AUTOMATIC,
    val activeModelName: String = "Needle 3 (Offline)",
    val activeSpeechName: String = "on-device",
    val skipCountdowns: Boolean = false,
    val overlayEnabled: Boolean = true,
    val bubbleScale: Float = 1.0f,
    val hybridThreshold: Float = 0.55f,
    val customEndpoint: CustomEndpointConfig = CustomEndpointConfig(),
    val needleInstalled: Boolean = true,
    val needleReady: Boolean = false,
    val whistleInstalled: Boolean = false,
    val mirageInstalled: Boolean = false,
    val mirageActive: Boolean = false,
    val hasApiConfigured: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val micGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val notificationsGranted: Boolean = true,
) {
    val allPermissionsGranted: Boolean
        get() = accessibilityEnabled && micGranted && notificationsGranted && overlayGranted

    val whistleActive: Boolean
        get() = whistleInstalled && voiceChoice == VoiceChoice.WHISTLE

    val needleActive: Boolean
        get() = needleInstalled && engineMode == EngineMode.NEEDLE3_OFFLINE
}

class SessionController(private val appContext: Context) {
    val secretStore = KeystoreSecretStore(appContext)
    val prefs = AppPreferences(appContext)
    val catalog = ActionCatalog(appContext)
    val needleEngine = NeedleEngine(appContext)
    val log = SessionLog()
    val modelRouter = ModelRouter(needleEngine, secretStore, catalog, prefs, log)
    val overlay = OverlayPillController(appContext, this)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(snapshotState())
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private var loop: AgentLoop? = null
    private var recognizer: SpeechRecognizing? = null
    private var mic: MicCapture? = null
    private var speechCollectJob: Job? = null
    private var statusCollectJob: Job? = null
    private var metricsCollectJob: Job? = null
    private var meterJob: Job? = null
    private var startedAtMs: Long? = null
    private var lastTask: TaskMetrics? = null
    private var lastListeningMode = true

    init {
        refreshPermissionsAndModels()
        if (!OfflineModelManager.isNeedleRemoved(appContext)) {
            scope.launch {
                val res = needleEngine.ensureLoaded()
                if (res.isSuccess) {
                    log.add("Needle 3 preloaded offline")
                } else {
                    log.add("Needle 3 preload notice: ${res.exceptionOrNull()?.message}")
                }
                updateState { it.copy(needleReady = needleEngine.isLoaded) }
            }
        }
    }

    fun refreshPermissionsAndModels() {
        val micOk = ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val notifOk = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val a11yOk = SkydroidAccessibilityService.instance.value != null
        val overlayOk = Settings.canDrawOverlays(appContext)
        val needleInstalled = OfflineModelManager.isInstalled(appContext, OfflinePack.NEEDLE3)
        val whistleInstalled = OfflineModelManager.isInstalled(appContext, OfflinePack.WHISTLE)
        val mirageInstalled = OfflineModelManager.isInstalled(appContext, OfflinePack.MIRAGE)
        if (!mirageInstalled && prefs.mirageEnabled) prefs.mirageEnabled = false
        if (!whistleInstalled && prefs.voiceChoice == VoiceChoice.WHISTLE) prefs.voiceChoice = VoiceChoice.ANDROID_ON_DEVICE
        updateState {
            it.copy(
                appearanceMode = prefs.appearanceMode,
                onboardingCompleted = prefs.onboardingCompleted,
                engineMode = prefs.engineMode,
                apiBackend = prefs.apiBackend,
                openRouterModelId = prefs.openRouterModelId,
                voiceChoice = prefs.voiceChoice,
                activeModelName = modelRouter.name,
                skipCountdowns = prefs.skipActionCountdowns,
                overlayEnabled = prefs.overlayEnabled,
                bubbleScale = prefs.bubbleScale,
                hybridThreshold = prefs.hybridConfidenceThreshold,
                customEndpoint = prefs.customEndpoint,
                needleInstalled = needleInstalled,
                needleReady = needleEngine.isLoaded,
                whistleInstalled = whistleInstalled,
                mirageInstalled = mirageInstalled,
                mirageActive = mirageInstalled && prefs.mirageEnabled,
                hasApiConfigured = modelRouter.hasConfiguredApi(),
                accessibilityEnabled = a11yOk,
                micGranted = micOk,
                overlayGranted = overlayOk,
                notificationsGranted = notifOk,
            )
        }
    }

    // MARK: - First-Launch Onboarding

    fun completeOnboarding(selectedMode: EngineMode) {
        prefs.engineMode = selectedMode
        prefs.onboardingCompleted = true
        modelRouter.rebuild()
        refreshPermissionsAndModels()
    }

    // MARK: - Live hot-switching (works anytime — stays inside selected tab!)

    fun switchEngineMode(mode: EngineMode) {
        if (prefs.engineMode == mode) return
        prefs.engineMode = mode
        modelRouter.rebuild()
        loop?.notifyModelSwapped()
        updateState {
            it.copy(
                engineMode = mode,
                activeModelName = modelRouter.name,
                hasApiConfigured = modelRouter.hasConfiguredApi(),
                problem = "",
            )
        }
        if (_state.value.isRunning) {
            overlay.update(_state.value)
        }
    }

    fun cycleQuickMode() {
        val next = when (prefs.engineMode) {
            EngineMode.NEEDLE3_OFFLINE -> if (modelRouter.hasConfiguredApi()) EngineMode.BYO_API else EngineMode.NEEDLE3_OFFLINE
            EngineMode.HYBRID -> EngineMode.NEEDLE3_OFFLINE
            EngineMode.BYO_API -> EngineMode.NEEDLE3_OFFLINE
        }
        if (next == prefs.engineMode) {
            updateState { it.copy(problem = "Add an API key in the Your API tab to switch.") }
            return
        }
        switchEngineMode(next)
    }

    fun updateApiBackend(backend: ApiBackend, modelId: String? = null) {
        prefs.apiBackend = backend
        if (modelId != null) prefs.openRouterModelId = modelId
        modelRouter.rebuild()
        loop?.notifyModelSwapped()
        updateState {
            it.copy(
                apiBackend = backend,
                openRouterModelId = prefs.openRouterModelId,
                activeModelName = modelRouter.name,
                hasApiConfigured = modelRouter.hasConfiguredApi(),
                problem = "",
            )
        }
    }

    fun updateCustomEndpoint(cfg: CustomEndpointConfig, apiKeyDraft: String?) {
        prefs.customEndpoint = cfg
        if (apiKeyDraft != null) {
            if (apiKeyDraft.isBlank()) secretStore.remove(KeystoreSecretStore.Name.CUSTOM_API_KEY)
            else secretStore.set(KeystoreSecretStore.Name.CUSTOM_API_KEY, apiKeyDraft.trim())
        }
        modelRouter.rebuild()
        loop?.notifyModelSwapped()
        updateState {
            it.copy(
                customEndpoint = cfg,
                activeModelName = modelRouter.name,
                hasApiConfigured = modelRouter.hasConfiguredApi(),
                problem = "",
            )
        }
    }

    fun updateHybridThreshold(value: Float) {
        prefs.hybridConfidenceThreshold = value
        modelRouter.rebuild()
        updateState { it.copy(hybridThreshold = prefs.hybridConfidenceThreshold) }
    }

    fun updateSkipCountdowns(skip: Boolean) {
        prefs.skipActionCountdowns = skip
        loop?.let { it.config = it.config.copy(confirmationSeconds = if (skip) 0 else 3) }
        updateState { it.copy(skipCountdowns = skip) }
    }

    fun updateOverlayEnabled(enabled: Boolean) {
        prefs.overlayEnabled = enabled
        updateState { it.copy(overlayEnabled = enabled) }
        if (_state.value.isRunning) {
            if (enabled && Settings.canDrawOverlays(appContext)) overlay.show(_state.value)
            else overlay.hide()
        }
    }

    fun updateAppearanceMode(mode: AppearanceMode) {
        prefs.appearanceMode = mode
        updateState { it.copy(appearanceMode = mode) }
        if (_state.value.isRunning) {
            overlay.update(_state.value)
        }
    }

    fun updateBubbleScale(scale: Float) {
        val clamped = scale.coerceIn(AppPreferences.MIN_BUBBLE_SCALE, AppPreferences.MAX_BUBBLE_SCALE)
        prefs.bubbleScale = clamped
        updateState { it.copy(bubbleScale = clamped) }
        overlay.updateScale(clamped)
    }

    fun switchVoiceChoice(choice: VoiceChoice) {
        prefs.voiceChoice = choice
        updateState { it.copy(voiceChoice = choice, problem = "") }
        if (_state.value.isRunning && lastListeningMode) {
            scope.launch { restartSpeechPipeline() }
        }
    }

    fun notifySecretsChanged() {
        modelRouter.rebuild()
        loop?.notifyModelSwapped()
        refreshPermissionsAndModels()
    }

    // MARK: - Offline Model Manager (Download / Use / Delete)

    suspend fun downloadOfflinePack(pack: OfflinePack, onProgress: (Float) -> Unit): Result<Unit> {
        val res = OfflineModelManager.download(appContext, pack, onProgress)
        if (res.isFailure) return Result.failure(res.exceptionOrNull()!!)
        if (pack == OfflinePack.NEEDLE3) {
            needleEngine.ensureLoaded()
        } else {
            needleEngine.ensureLoaded()
            needleEngine.reloadExtraPacks()
        }
        refreshPermissionsAndModels()
        return Result.success(Unit)
    }

    fun activateOfflinePack(pack: OfflinePack) {
        if (!OfflineModelManager.isInstalled(appContext, pack)) return
        scope.launch {
            when (pack) {
                OfflinePack.NEEDLE3 -> {
                    needleEngine.ensureLoaded()
                    switchEngineMode(EngineMode.NEEDLE3_OFFLINE)
                }
                OfflinePack.WHISTLE -> {
                    needleEngine.ensureLoaded()
                    needleEngine.reloadExtraPacks()
                    switchVoiceChoice(VoiceChoice.WHISTLE)
                }
                OfflinePack.MIRAGE -> {
                    needleEngine.ensureLoaded()
                    needleEngine.reloadExtraPacks()
                    prefs.mirageEnabled = true
                }
            }
            refreshPermissionsAndModels()
        }
    }

    fun deleteOfflinePack(pack: OfflinePack) {
        OfflineModelManager.delete(appContext, pack)
        needleEngine.markPackDeleted(pack)
        when (pack) {
            OfflinePack.NEEDLE3 -> {
                if (prefs.engineMode == EngineMode.NEEDLE3_OFFLINE && modelRouter.hasConfiguredApi()) {
                    prefs.engineMode = EngineMode.BYO_API
                }
                modelRouter.rebuild()
            }
            OfflinePack.WHISTLE -> {
                if (prefs.voiceChoice == VoiceChoice.WHISTLE) {
                    prefs.voiceChoice = VoiceChoice.ANDROID_ON_DEVICE
                    if (_state.value.isRunning && lastListeningMode) {
                        scope.launch { restartSpeechPipeline() }
                    }
                }
            }
            OfflinePack.MIRAGE -> {
                prefs.mirageEnabled = false
            }
        }
        refreshPermissionsAndModels()
    }

    // MARK: - Session Lifecycle

    fun start(listening: Boolean = true) {
        if (_state.value.isRunning || _state.value.isStarting) return
        refreshPermissionsAndModels()
        val phone = SkydroidAccessibilityService.instance.value
        if (phone == null) {
            updateState { it.copy(problem = "Enable Skydroid Screen Control in Accessibility.") }
            return
        }
        if (listening && !_state.value.micGranted) {
            updateState { it.copy(problem = "Grant Microphone permission to talk.") }
            return
        }
        lastListeningMode = listening
        updateState {
            it.copy(isStarting = true, problem = "", utterances = emptyList(), phase = AgentPhase.THINKING, label = "Starting", heard = "")
        }
        scope.launch {
            try {
                SkydroidForegroundService.start(appContext)
                modelRouter.rebuild()
                if (prefs.engineMode != EngineMode.BYO_API) {
                    val res = needleEngine.ensureLoaded()
                    if (res.isFailure && prefs.engineMode == EngineMode.NEEDLE3_OFFLINE) {
                        throw res.exceptionOrNull()!!
                    }
                }
                val cfg = AgentLoopConfig(confirmationSeconds = if (prefs.skipActionCountdowns) 0 else 3)
                val newLoop = AgentLoop(
                    phone = LoggedPhoneControl(phone, log),
                    model = modelRouter,
                    config = cfg,
                )
                loop = newLoop
                followLoop(newLoop)
                if (listening) {
                    startSpeechPipeline(newLoop)
                } else {
                    log.add("session started without speech (text/debug mode)")
                }
                startedAtMs = System.currentTimeMillis()
                updateState {
                    it.copy(
                        isStarting = false,
                        isRunning = true,
                        phase = AgentPhase.LISTENING,
                        label = "Listening",
                        needleReady = needleEngine.isLoaded,
                        activeModelName = modelRouter.name,
                    )
                }
                if (prefs.overlayEnabled && Settings.canDrawOverlays(appContext)) {
                    overlay.show(_state.value)
                }
                startMeterLoop()
            } catch (e: Throwable) {
                log.add("start failed: ${e.message}")
                updateState {
                    it.copy(
                        isStarting = false,
                        isRunning = false,
                        phase = AgentPhase.ERROR,
                        label = "Idle",
                        problem = e.message ?: "Couldn't start session.",
                    )
                }
                teardown()
            }
        }
    }

    fun stop() {
        scope.launch {
            teardown()
            updateState {
                it.copy(isRunning = false, isStarting = false, phase = AgentPhase.LISTENING, label = "Idle", heard = "", countdown = null, level = 0f)
            }
        }
    }

    fun cancelConfirmation() {
        scope.launch { loop?.cancelPendingConfirmation() }
    }

    fun injectUtterance(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        val cur = loop ?: return
        updateState { it.copy(utterances = it.utterances + cleaned) }
        log.add("injected: $cleaned")
        cur.handleUtterance(cleaned)
    }

    fun injectPartial(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        loop?.handlePartial(cleaned)
    }

    suspend fun lookJson(): Map<String, Any?> {
        val phone = SkydroidAccessibilityService.instance.value ?: return mapOf("error" to "accessibility service inactive")
        val began = System.currentTimeMillis()
        val obs = phone.observe(includeImage = true)
        return mapOf(
            "took_ms" to (System.currentTimeMillis() - began),
            "app" to obs.appBundleID,
            "size" to listOf(obs.width, obs.height),
            "image_bytes" to (obs.jpeg?.size ?: 0),
            "elements" to obs.elements.map { "${it.index} ${it.kind} \"${it.label}\" at ${it.centerX.toInt()},${it.centerY.toInt()}" },
        )
    }

    fun statusSnapshot(): Map<String, Any?> = mapOf(
        "running" to _state.value.isRunning,
        "phase" to _state.value.phase.wireName,
        "label" to _state.value.label,
        "heard" to _state.value.heard,
        "mode" to _state.value.engineMode.wire,
        "model" to _state.value.activeModelName,
        "speech" to _state.value.activeSpeechName,
        "needle_ready" to needleEngine.isLoaded,
        "mirage_active" to _state.value.mirageActive,
        "bubble_scale" to _state.value.bubbleScale,
        "accessibility" to (SkydroidAccessibilityService.instance.value != null),
        "secrets" to secretStore.present(),
        "uptime_s" to (startedAtMs?.let { (System.currentTimeMillis() - it) / 1000.0 } ?: 0.0),
        "last_task" to lastTask?.let {
            mapOf(
                "instruction" to it.instruction,
                "outcome" to it.outcome.toString(),
                "actions" to it.actions,
                "model_calls" to it.modelCalls,
                "total_ms" to it.totalTimeMs,
            )
        },
        "log" to log.recent(),
    )

    private suspend fun startSpeechPipeline(targetLoop: AgentLoop) {
        val (rec, recName) = buildRecognizer()
        recognizer = rec
        updateState { it.copy(activeSpeechName = recName) }
        rec.start(MicCapture.SAMPLE_RATE.toDouble())
        speechCollectJob = scope.launch {
            rec.events.collect { ev -> handleSpeechEvent(ev, targetLoop) }
        }
        val usesOwnMic = rec is AndroidSpeechRecognizerAdapter
        val m = MicCapture(
            context = appContext,
            onPcm16 = { data -> if (!usesOwnMic) rec.append(data) },
            onRouteChanged = { scope.launch { restartSpeechPipeline() } },
            onStalled = { msg ->
                scope.launch {
                    updateState { it.copy(problem = msg) }
                    stop()
                }
            },
        )
        mic = m
        if (!usesOwnMic) {
            m.start(meterOnly = false)
        }
        log.add("speech started: $recName")
    }

    private suspend fun restartSpeechPipeline() {
        val activeLoop = loop ?: return
        detachSpeechOnly()
        delay(200L)
        if (loop === activeLoop && _state.value.isRunning) {
            try {
                startSpeechPipeline(activeLoop)
            } catch (e: Throwable) {
                updateState { it.copy(problem = e.message ?: "Speech restart failed.") }
            }
        }
    }

    private fun buildRecognizer(): Pair<SpeechRecognizing, String> {
        val sonioxKey = secretStore.get(KeystoreSecretStore.Name.SONIOX)
        val openRouterKey = secretStore.get(KeystoreSecretStore.Name.OPENROUTER)
        return when (val choice = prefs.voiceChoice) {
            VoiceChoice.AUTOMATIC -> when {
                OfflineModelManager.isInstalled(appContext, OfflinePack.WHISTLE) && needleEngine.hasSpeechPack ->
                    WhistleSpeechRecognizer(needleEngine) to "whistle"
                else -> AndroidSpeechRecognizerAdapter(appContext, preferOffline = true) to "android on-device"
            }
            VoiceChoice.ANDROID_ON_DEVICE ->
                AndroidSpeechRecognizerAdapter(appContext, preferOffline = true) to "android on-device"
            VoiceChoice.WHISTLE -> {
                if (!OfflineModelManager.isInstalled(appContext, OfflinePack.WHISTLE)) {
                    throw IllegalStateException("Download Whistle in Settings first.")
                }
                WhistleSpeechRecognizer(needleEngine) to "whistle"
            }
            VoiceChoice.SONIOX -> {
                if (sonioxKey == null) throw IllegalStateException("Add a Soniox API key first.")
                SonioxSpeechRecognizer(apiKey = sonioxKey) to "soniox"
            }
            else -> {
                val orModel = choice.openRouterModel
                    ?: return AndroidSpeechRecognizerAdapter(appContext, preferOffline = true) to "android on-device"
                if (openRouterKey == null) throw IllegalStateException("Add an OpenRouter API key first.")
                OpenRouterSpeechRecognizer(apiKey = openRouterKey, model = orModel) to orModel.wireId
            }
        }
    }

    private fun handleSpeechEvent(event: SpeechEvent, targetLoop: AgentLoop) {
        if (loop !== targetLoop) return
        when (event) {
            is SpeechEvent.Partial -> {
                if (_state.value.phase == AgentPhase.LISTENING) {
                    updateState { it.copy(heard = event.text) }
                }
                targetLoop.handlePartial(event.text)
            }
            is SpeechEvent.Utterance -> {
                updateState { it.copy(utterances = it.utterances + event.text, heard = event.text) }
                log.add("heard: ${event.text}")
                targetLoop.handleUtterance(event.text)
            }
            is SpeechEvent.Failed -> {
                log.add("speech failed: ${event.reason}")
                updateState { it.copy(problem = event.reason) }
                stop()
            }
        }
    }

    private fun followLoop(targetLoop: AgentLoop) {
        statusCollectJob = scope.launch {
            targetLoop.statuses.collect { st ->
                if (loop !== targetLoop) return@collect
                updateState {
                    it.copy(
                        phase = st.phase,
                        label = st.label,
                        heard = st.detail.ifEmpty { it.utterances.lastOrNull().orEmpty() },
                        countdown = st.countdown?.let { c -> kotlin.math.ceil(c).toInt() },
                    )
                }
                val s = _state.value
                SkydroidForegroundService.update(appContext, s)
                if (prefs.overlayEnabled) overlay.update(s)
            }
        }
        metricsCollectJob = scope.launch {
            targetLoop.metrics.collect { m ->
                lastTask = m
                log.add("task ${m.outcome}: ${m.actions} actions, ${m.modelCalls} calls, ${m.totalTimeMs} ms")
            }
        }
    }

    private fun startMeterLoop() {
        meterJob?.cancel()
        meterJob = scope.launch {
            while (_state.value.isRunning) {
                val lvl = mic?.level ?: 0f
                if (lvl != _state.value.level) {
                    updateState { it.copy(level = lvl) }
                }
                delay(100L)
            }
        }
    }

    private suspend fun detachSpeechOnly() {
        speechCollectJob?.cancel()
        speechCollectJob = null
        mic?.stop()
        mic = null
        val old = recognizer
        recognizer = null
        old?.stop()
    }

    private suspend fun teardown() {
        meterJob?.cancel()
        meterJob = null
        statusCollectJob?.cancel()
        statusCollectJob = null
        metricsCollectJob?.cancel()
        metricsCollectJob = null
        detachSpeechOnly()
        val oldLoop = loop
        loop = null
        oldLoop?.stop()
        overlay.hide()
        SkydroidForegroundService.stop(appContext)
        startedAtMs = null
    }

    private fun updateState(transform: (SessionUiState) -> SessionUiState) {
        _state.value = transform(_state.value)
    }

    private fun snapshotState(): SessionUiState = SessionUiState(
        appearanceMode = prefs.appearanceMode,
        onboardingCompleted = prefs.onboardingCompleted,
        engineMode = prefs.engineMode,
        apiBackend = prefs.apiBackend,
        openRouterModelId = prefs.openRouterModelId,
        voiceChoice = prefs.voiceChoice,
        skipCountdowns = prefs.skipActionCountdowns,
        overlayEnabled = prefs.overlayEnabled,
        bubbleScale = prefs.bubbleScale,
        hybridThreshold = prefs.hybridConfidenceThreshold,
        customEndpoint = prefs.customEndpoint,
    )
}
