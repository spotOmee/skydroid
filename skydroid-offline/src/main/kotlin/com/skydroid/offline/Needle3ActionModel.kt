package com.skydroid.offline

import com.skydroid.protocol.Action
import com.skydroid.protocol.ActionModel
import com.skydroid.protocol.ModelEvent
import com.skydroid.protocol.ModelRequest
import com.skydroid.protocol.ModelTiming
import com.skydroid.protocol.ScreenElement
import com.skydroid.protocol.SwipeDirection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Thrown when Needle 3 returns low confidence or refuses an off-topic/ambiguous screen so the
 * Hybrid router can optionally escalate to a user-configured BYO vision API.
 */
class NeedleLowConfidenceException(
    message: String,
    val confidence: Double,
    val suggestedAction: Action? = null,
) : Exception(message)

/**
 * Default offline [ActionModel] powered by Cactus Compute's **Needle 3** (`needle3.cact`).
 *
 * Because Needle 3 is text-only and optimized for narrow tool schemas:
 * 1. Shortlists visible accessibility nodes to at most 10 relevant candidates.
 * 2. Compiles a strict grammar-constrained tool schema with enum-bound `element_id`s.
 * 3. Calls `cactus_reset()` between turns to avoid history contamination.
 * 4. Gates execution on Needle 3's calibrated `confidence` score (`highThreshold` / `lowThreshold`).
 */
class Needle3ActionModel(
    private val engine: NeedleEngine,
    private val highConfidence: Double = 0.70,
    private val lowConfidence: Double = 0.40,
    private val escalateOnLowConfidence: Boolean = false,
) : ActionModel {

    override val name: String = "Needle 3 (Offline)"

    override fun actions(request: ModelRequest): Flow<ModelEvent> = flow {
        val startNs = System.nanoTime()
        // Never blindly fire incomplete intents while user is mid-sentence for Needle 3 except clear "open <app>".
        val quickOpen = extractSimpleOpenApp(request.instruction)
        if (quickOpen != null && request.history.isEmpty()) {
            val ms = (System.nanoTime() - startNs) / 1_000_000.0
            emit(ModelEvent.ActionEmitted(Action.Open(quickOpen)))
            if (!request.sentenceUnfinished) {
                emit(ModelEvent.ActionEmitted(Action.Done("Opening $quickOpen")))
            }
            emit(ModelEvent.Finished(ModelTiming(ms, ms, ms, confidence = 0.99)))
            return@flow
        }

        if (request.sentenceUnfinished) {
            val ms = (System.nanoTime() - startNs) / 1_000_000.0
            emit(ModelEvent.ActionEmitted(Action.Wait(0.2)))
            emit(ModelEvent.Finished(ModelTiming(ms, ms, ms, confidence = 1.0)))
            return@flow
        }

        val candidates = ElementShortlister.shortlist(request.instruction, request.observation.elements, limit = 10)
        val systemFacts = buildSystemPrompt(request, candidates)
        val toolsJson = buildToolSchema(candidates)
        val prompt = buildUserPrompt(request, candidates)

        val rawEnvelope = engine.complete(
            systemPrompt = systemFacts,
            toolsJson = toolsJson,
            userInput = prompt,
            maxNewTokens = 256,
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

        val parsed = parseEnvelope(rawEnvelope)
        val confidence = parsed.confidence
        val primaryCalls = parsed.functionCalls
        val suppressedCalls = parsed.suppressedCalls

        val effectiveCalls = primaryCalls.ifEmpty { suppressedCalls }
        if (effectiveCalls.isEmpty()) {
            val reason = parsed.reasoning.ifBlank { "Needle 3 isn't sure what to do on this screen." }
            if (escalateOnLowConfidence) {
                throw NeedleLowConfidenceException(reason, confidence)
            }
            emit(ModelEvent.ActionEmitted(Action.Say(reason.take(120))))
            emit(ModelEvent.ActionEmitted(Action.Done("Need clearer instruction")))
            emit(ModelEvent.Finished(ModelTiming(elapsedMs, elapsedMs, elapsedMs, confidence = confidence)))
            return@flow
        }

        if (confidence < lowConfidence || (primaryCalls.isEmpty() && suppressedCalls.isNotEmpty())) {
            val msg = "Low confidence (${(confidence * 100).toInt()}%) — repeat command or switch to your API."
            if (escalateOnLowConfidence) {
                throw NeedleLowConfidenceException(msg, confidence)
            }
            emit(ModelEvent.ActionEmitted(Action.Say(msg)))
            emit(ModelEvent.ActionEmitted(Action.Done("Stopped for safety")))
            emit(ModelEvent.Finished(ModelTiming(elapsedMs, elapsedMs, elapsedMs, confidence = confidence)))
            return@flow
        }

        val actions = effectiveCalls.mapNotNull { mapToolCall(it.name, it.arguments) }
        if (actions.isEmpty()) {
            if (escalateOnLowConfidence) {
                throw NeedleLowConfidenceException("Needle 3 returned no mapped action.", confidence)
            }
            emit(ModelEvent.ActionEmitted(Action.Say("Couldn't match an action on this screen.")))
            emit(ModelEvent.ActionEmitted(Action.Done("No action")))
            emit(ModelEvent.Finished(ModelTiming(elapsedMs, elapsedMs, elapsedMs, confidence = confidence)))
            return@flow
        }

        // Medium confidence triggers a cancellable RiskGate countdown before touching the screen.
        if (confidence < highConfidence && actions.any { it.touchesPhone }) {
            emit(ModelEvent.ActionEmitted(Action.Confirm("Needle 3 (${(confidence * 100).toInt()}% sure): ${actions.first().describeShort()}")))
        }
        for (action in actions) {
            emit(ModelEvent.ActionEmitted(action))
        }
        emit(ModelEvent.Finished(ModelTiming(elapsedMs, elapsedMs, elapsedMs, confidence = confidence)))
    }

    private fun extractSimpleOpenApp(instruction: String): String? {
        val m = simpleOpenRegex.matchEntire(instruction.trim()) ?: return null
        val app = m.groupValues[1].trim().trimEnd('.', '!', '?')
        // Do not shortcut compound instructions like "open Maps and search coffee".
        if (app.contains(" and ", ignoreCase = true) || app.contains(" then ", ignoreCase = true) || app.contains(",")) {
            return null
        }
        return app.takeIf { it.isNotEmpty() && it.length <= 32 }
    }

    private fun buildSystemPrompt(request: ModelRequest, candidates: List<ScreenElement>): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd EEE HH:mm", Locale.US).format(Date())
        val sb = StringBuilder()
        sb.append("date: ").append(dateStr).append("; device: android phone; app: ")
            .append(request.observation.appBundleID.ifEmpty { "unknown" })
            .append("; keyboard: ").append(if (request.observation.keyboardVisible) "up" else "hidden")
        if (candidates.isNotEmpty()) {
            sb.append("; visible controls: ")
            sb.append(candidates.joinToString(", ") { el ->
                val lbl = el.label.ifBlank { el.identifier.substringAfterLast('/') }.take(36)
                "#${el.index} ${el.kind} '$lbl'"
            })
        }
        return sb.toString()
    }

    private fun buildUserPrompt(request: ModelRequest, candidates: List<ScreenElement>): String {
        val sb = StringBuilder()
        sb.append(request.instruction.trim())
        if (request.history.isNotEmpty()) {
            val recent = request.history.takeLast(3).joinToString("; ") { step ->
                val tgt = if (step.target.isNotEmpty()) " (${step.target})" else ""
                "${step.action.describeShort()}$tgt -> ${step.outcome}"
            }
            sb.append("\nAlready done: ").append(recent)
        }
        if (candidates.isNotEmpty()) {
            sb.append("\nControls:\n")
            for (c in candidates) {
                val lbl = c.label.ifBlank { c.identifier.substringAfterLast('/') }.take(40)
                sb.append(c.index).append(": ").append(c.kind).append(" \"").append(lbl).append("\"\n")
            }
        }
        return sb.toString().trim()
    }

    private fun buildToolSchema(candidates: List<ScreenElement>): String {
        val tools = buildJsonArray {
            add(toolDef("open_app", "Open or launch an Android app by name", buildJsonObject {
                put("app_name", buildJsonObject {
                    put("type", "string")
                    put("description", "Name of the app to open, e.g. Calculator, Maps, Settings, Camera")
                })
            }, listOf("app_name")))

            if (candidates.isNotEmpty()) {
                add(toolDef("tap_element", "Tap one visible button, key, tab, switch or field by its control number", buildJsonObject {
                    put("element_id", buildJsonObject {
                        put("type", "integer")
                        put("enum", buildJsonArray { candidates.forEach { add(JsonPrimitive(it.index)) } })
                        put("description", "Control number from the visible Controls list")
                    })
                }, listOf("element_id")))
            }

            add(toolDef("type_text", "Type text into the focused text field or search box", buildJsonObject {
                put("text", buildJsonObject {
                    put("type", "string")
                    put("description", "Exact text to type")
                })
            }, listOf("text")))

            add(toolDef("press_enter", "Press Enter, Return, Search or Send on the keyboard", buildJsonObject {}, emptyList()))

            add(toolDef("scroll", "Scroll the screen up, down, left or right", buildJsonObject {
                put("direction", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        listOf("up", "down", "left", "right").forEach { add(JsonPrimitive(it)) }
                    })
                })
            }, listOf("direction")))

            add(toolDef("go_home", "Go to the Android home screen", buildJsonObject {}, emptyList()))
            add(toolDef("go_back", "Go back to the previous screen", buildJsonObject {}, emptyList()))

            add(toolDef("system_intent", "Perform a quick Android system action like setting an alarm, timer, call, web search or opening Wi-Fi/Bluetooth settings", buildJsonObject {
                put("kind", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        listOf("alarm", "timer", "call", "search_web", "settings_wifi", "settings_bluetooth", "settings_display", "compose_post")
                            .forEach { add(JsonPrimitive(it)) }
                    })
                })
                put("value", buildJsonObject {
                    put("type", "string")
                    put("description", "Time, duration, phone number, or search query")
                })
            }, listOf("kind", "value")))

            add(toolDef("say_answer", "Read back a short answer from what is on screen", buildJsonObject {
                put("text", buildJsonObject { put("type", "string") })
            }, listOf("text")))

            add(toolDef("done", "Mark the user's request complete", buildJsonObject {
                put("summary", buildJsonObject { put("type", "string") })
            }, listOf("summary")))
        }
        return tools.toString()
    }

    private fun toolDef(name: String, description: String, props: JsonObject, required: List<String>): JsonObject =
        buildJsonObject {
            put("name", name)
            put("description", description)
            put("parameters", buildJsonObject {
                put("type", "object")
                put("properties", props)
                put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
            })
        }

    private fun mapToolCall(name: String, args: JsonObject): Action? = when (name) {
        "open_app" -> args["app_name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { Action.Open(it) }
        "tap_element" -> args["element_id"]?.jsonPrimitive?.intOrNull?.let { Action.Tap(it) }
        "type_text" -> args["text"]?.jsonPrimitive?.contentOrNull?.let { Action.Type(it) }
        "press_enter" -> Action.Enter
        "scroll" -> args["direction"]?.jsonPrimitive?.contentOrNull?.let { SwipeDirection.fromWire(it) }?.let { Action.Swipe(it) }
        "go_home" -> Action.Home
        "go_back" -> Action.Back
        "system_intent" -> {
            val kind = args["kind"]?.jsonPrimitive?.contentOrNull ?: return null
            val value = args["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
            Action.SystemIntent(kind, value)
        }
        "say_answer" -> args["text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { Action.Say(it) }
        "done" -> Action.Done(args["summary"]?.jsonPrimitive?.contentOrNull.orEmpty())
        else -> null
    }

    private data class ToolCall(val name: String, val arguments: JsonObject)
    private data class ParsedEnvelope(
        val functionCalls: List<ToolCall>,
        val suppressedCalls: List<ToolCall>,
        val confidence: Double,
        val reasoning: String,
    )

    private fun parseEnvelope(raw: String): ParsedEnvelope {
        val obj = json.parseToJsonElement(raw).jsonObject
        fun readCalls(key: String): List<ToolCall> {
            val arr = obj[key] as? JsonArray ?: return emptyList()
            return arr.mapNotNull { el ->
                val callObj = el as? JsonObject ?: return@mapNotNull null
                val name = callObj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val args = (callObj["arguments"] as? JsonObject) ?: JsonObject(emptyMap())
                ToolCall(name, args)
            }
        }
        val confidence = obj["confidence"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val reasoning = obj["reasoning"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return ParsedEnvelope(
            functionCalls = readCalls("function_calls"),
            suppressedCalls = readCalls("suppressed_calls"),
            confidence = confidence.coerceIn(0.0, 1.0),
            reasoning = reasoning,
        )
    }

    private fun Action.describeShort(): String = when (this) {
        is Action.Tap -> "tap #$element"
        is Action.TapPoint -> "tap (${x.toInt()},${y.toInt()})"
        is Action.Type -> "type \"$text\""
        Action.Enter -> "enter"
        is Action.Swipe -> "scroll ${direction.wireName}"
        Action.Home -> "home"
        Action.Back -> "back"
        is Action.Open -> "open $app"
        is Action.SystemIntent -> "$kind $value"
        is Action.Wait -> "wait"
        is Action.Confirm -> "confirm"
        is Action.Say -> "say"
        is Action.Done -> "done"
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val simpleOpenRegex = Regex("""^(?:please\s+|can you\s+|could you\s+)?(?:open|launch|start)\s+(?:the\s+)?([A-Za-z0-9 .+\-]{2,32})[.!?]*$""", RegexOption.IGNORE_CASE)
    }
}
