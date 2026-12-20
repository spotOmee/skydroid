package com.skydroid.app.session

import com.skydroid.actionmodels.ActionPreset
import com.skydroid.actionmodels.FallbackActionModel
import com.skydroid.actionmodels.ModelPresets
import com.skydroid.actionmodels.RetryingActionModel
import com.skydroid.app.catalog.ActionCatalog
import com.skydroid.app.security.KeystoreSecretStore
import com.skydroid.offline.Needle3ActionModel
import com.skydroid.offline.NeedleEngine
import com.skydroid.offline.NeedleLowConfidenceException
import com.skydroid.protocol.ActionModel
import com.skydroid.protocol.ModelEvent
import com.skydroid.protocol.ModelRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.concurrent.atomic.AtomicReference

/**
 * Hot-swappable [ActionModel] router.
 * Switching between **Needle 3 (default offline)**, **Hybrid**, and **BYO API** updates
 * [activeRef] immediately with zero restart of the AccessibilityService or microphone.
 */
class ModelRouter(
    private val needleEngine: NeedleEngine,
    private val secretStore: KeystoreSecretStore,
    private val catalog: ActionCatalog,
    private val prefs: AppPreferences,
    private val log: SessionLog,
) : ActionModel {

    private val activeRef = AtomicReference<ActionModel>()

    override val name: String get() = activeRef.get()?.name ?: "Needle 3 (Offline)"

    init {
        rebuild()
    }

    fun hasConfiguredApi(): Boolean = buildApiModel() != null

    /**
     * Rebuilds the active model chain from the latest preferences and API keys.
     * Throws only if caller explicitly asks for validation; otherwise safely falls back to Needle 3.
     */
    fun rebuild(): ActionModel {
        val model: ActionModel = when (prefs.engineMode) {
            EngineMode.NEEDLE3_OFFLINE -> {
                LoggedActionModel(
                    Needle3ActionModel(
                        engine = needleEngine,
                        highConfidence = 0.70,
                        lowConfidence = 0.40,
                        escalateOnLowConfidence = false,
                    ),
                    log,
                )
            }
            EngineMode.HYBRID -> {
                val threshold = prefs.hybridConfidenceThreshold.toDouble()
                val needle = LoggedActionModel(
                    Needle3ActionModel(
                        engine = needleEngine,
                        highConfidence = 0.70,
                        lowConfidence = threshold,
                        escalateOnLowConfidence = true,
                    ),
                    log,
                )
                val cloud = buildApiModel()
                if (cloud != null) {
                    HybridActionModel(needle, cloud)
                } else {
                    log.add("hybrid requested without API key — staying on Needle 3")
                    LoggedActionModel(
                        Needle3ActionModel(
                            engine = needleEngine,
                            highConfidence = 0.70,
                            lowConfidence = 0.40,
                            escalateOnLowConfidence = false,
                        ),
                        log,
                    )
                }
            }
            EngineMode.BYO_API -> {
                buildApiModel() ?: run {
                    log.add("BYO API selected without configured key — falling back to Needle 3")
                    LoggedActionModel(
                        Needle3ActionModel(
                            engine = needleEngine,
                            highConfidence = 0.70,
                            lowConfidence = 0.40,
                            escalateOnLowConfidence = false,
                        ),
                        log,
                    )
                }
            }
        }
        activeRef.set(model)
        log.add("active model -> ${model.name}")
        return model
    }

    override fun actions(request: ModelRequest): Flow<ModelEvent> {
        val snapshot = activeRef.get() ?: rebuild()
        return snapshot.actions(request)
    }

    private fun buildApiModel(): ActionModel? {
        val openRouterKey = secretStore.get(KeystoreSecretStore.Name.OPENROUTER)
        val cerebrasKey = secretStore.get(KeystoreSecretStore.Name.CEREBRAS)
        val gmiKey = secretStore.get(KeystoreSecretStore.Name.GMI)
        val customCfg = prefs.customEndpoint
        val customKey = secretStore.get(KeystoreSecretStore.Name.CUSTOM_API_KEY).orEmpty()

        return when (prefs.apiBackend) {
            ApiBackend.OPEN_ROUTER_AUTO -> {
                if (openRouterKey == null) return fallbackChain(cerebrasKey, gmiKey, customCfg, customKey)
                val (p, s) = catalog.buildOpenRouterModels(
                    choiceKey = "automatic",
                    primaryId = ActionPreset.DEEP_SEEK.id,
                    automatic = true,
                    apiKey = openRouterKey,
                )
                val primary = RetryingActionModel(LoggedActionModel(p, log))
                val secondary = s?.let { LoggedActionModel(it, log) }
                if (secondary != null) FallbackActionModel(primary, secondary) else primary
            }
            ApiBackend.OPEN_ROUTER_MODEL -> {
                if (openRouterKey == null) return null
                val id = prefs.openRouterModelId
                val (p, _) = catalog.buildOpenRouterModels(
                    choiceKey = id,
                    primaryId = id,
                    automatic = false,
                    apiKey = openRouterKey,
                )
                RetryingActionModel(LoggedActionModel(p, log))
            }
            ApiBackend.CEREBRAS -> {
                cerebrasKey?.let { RetryingActionModel(LoggedActionModel(ModelPresets.inkling(it), log)) }
            }
            ApiBackend.GMI -> {
                gmiKey?.let {
                    FallbackActionModel(
                        primary = LoggedActionModel(ModelPresets.gmiTerra(it), log),
                        secondary = LoggedActionModel(ModelPresets.gmiFlashLite(it), log),
                    )
                }
            }
            ApiBackend.CUSTOM -> {
                if (customCfg.baseUrl.isBlank() || customCfg.model.isBlank()) return null
                RetryingActionModel(
                    LoggedActionModel(
                        ModelPresets.customOpenAi(
                            baseUrl = customCfg.baseUrl,
                            model = customCfg.model,
                            apiKey = customKey,
                            label = customCfg.label,
                            sendsScreenshot = customCfg.sendsScreenshot,
                            coordinates = customCfg.coordinates,
                        ),
                        log,
                    ),
                )
            }
        }
    }

    private fun fallbackChain(
        cerebrasKey: String?,
        gmiKey: String?,
        customCfg: CustomEndpointConfig,
        customKey: String,
    ): ActionModel? {
        val primary = cerebrasKey?.let { RetryingActionModel(LoggedActionModel(ModelPresets.inkling(it), log)) }
        val secondary = gmiKey?.let { LoggedActionModel(ModelPresets.gmiTerra(it), log) }
        if (primary != null && secondary != null) return FallbackActionModel(primary, secondary)
        if (primary != null) return primary
        if (secondary != null) return secondary
        if (customCfg.baseUrl.isNotBlank() && customCfg.model.isNotBlank()) {
            return LoggedActionModel(
                ModelPresets.customOpenAi(
                    baseUrl = customCfg.baseUrl,
                    model = customCfg.model,
                    apiKey = customKey,
                    label = customCfg.label,
                    sendsScreenshot = customCfg.sendsScreenshot,
                    coordinates = customCfg.coordinates,
                ),
                log,
            )
        }
        return null
    }
}

private class HybridActionModel(
    private val needle: ActionModel,
    private val api: ActionModel,
) : ActionModel {
    override val name: String get() = "Hybrid (${needle.name} -> ${api.name})"

    override fun actions(request: ModelRequest): Flow<ModelEvent> = flow {
        var emitted = false
        try {
            needle.actions(request).collect { ev ->
                if (ev is ModelEvent.ActionEmitted) emitted = true
                emit(ev)
            }
        } catch (_: NeedleLowConfidenceException) {
            if (!emitted) {
                api.actions(request).collect { emit(it) }
            }
        }
    }
}
