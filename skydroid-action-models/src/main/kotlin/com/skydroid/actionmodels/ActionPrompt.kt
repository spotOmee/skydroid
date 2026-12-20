package com.skydroid.actionmodels

import com.skydroid.protocol.Action
import com.skydroid.protocol.ModelRequest
import com.skydroid.protocol.Observation
import com.skydroid.protocol.ScreenElement
import kotlin.math.round

enum class ModelCoordinates {
    POINTS,
    NORMALIZED_1000;

    fun fromScreen(x: Double, y: Double, width: Double, height: Double): Pair<Double, Double> = when (this) {
        POINTS -> x to y
        NORMALIZED_1000 -> {
            val nx = if (width > 0.0) x * 1000.0 / width else 0.0
            val ny = if (height > 0.0) y * 1000.0 / height else 0.0
            nx to ny
        }
    }

    fun toScreen(action: Action, width: Double, height: Double): Action {
        if (action !is Action.TapPoint || this != NORMALIZED_1000) return action
        fun scale(v: Double, extent: Double): Double {
            val scaled = v * extent / 1000.0
            return if (v in 0.0..1000.0) round(scaled) else scaled
        }
        return Action.TapPoint(scale(action.x, width), scale(action.y, height))
    }

    fun fromScreen(action: Action, width: Double, height: Double): Action {
        if (action !is Action.TapPoint || this != NORMALIZED_1000) return action
        val (nx, ny) = fromScreen(action.x, action.y, width, height)
        return Action.TapPoint(round(nx), round(ny))
    }
}

object ActionPrompt {
    fun system(coordinates: ModelCoordinates = ModelCoordinates.POINTS): String {
        val tapPoint: String
        val readPoint: String
        when (coordinates) {
            ModelCoordinates.POINTS -> {
                tapPoint = "tap a point in screen pixels (not 0-1000), origin top left"
                readPoint = "read it from the screenshot"
            }
            ModelCoordinates.NORMALIZED_1000 -> {
                tapPoint = "tap a point, 0-1000 across and 0-1000 down the screen"
                readPoint = "read it from the screenshot"
            }
        }
        return """
            You operate the user's Android phone. Each message gives their instruction, the steps already taken, the screen size, a numbered list of visible elements and usually a screenshot.

            You have no tools. Reply in plain text with actions only, one per line, nothing else:
            tap <n>                 tap element n of the list
            tap_xy <x> <y>          $tapPoint
            type "<text>"           type into the focused field
            enter                   press the keyboard's Return, Search or Send key
            swipe <up|down|left|right>
            back                    go back to the previous screen
            home                    go to the Home screen
            open "<app name>"       open an app directly
            wait <seconds>
            confirm "<what>"        announce a risky action before it
            say "<text>"            a short answer for the user
            done "<few words>"      the instruction is complete

            Rules:
            - Emit every action you can decide from this screen, in order, then stop. Unless you emitted done, you will then be shown the new screen. Stop after an action that leads to a screen you cannot see yet.
            - Prefer tap <n> on the most specific control. Match its label, position and icon. For a new post choose "Compose post" or "New post" over a generic "add"; opening a draft is not permission to press Post. Use tap_xy only for something in the screenshot that no listed element fits. Copy its y from a listed element in the same row and its x from one in the same column; otherwise $readPoint.
            - A key listed as "unlabelled key" is on screen but Android gave no name for it: tell which key it is from the screenshot at that position.
            - The small floating Skydroid bubble overlay is this assistant's own status. Ignore it.
            - type needs a focused field: tap the field first unless the keyboard is up.
            - Right before an action that sends, posts, pays, buys or deletes, emit confirm "<what it will do>".
            - Answer questions with say, from what is on the screen.
            - An instruction marked unfinished is cut off mid-sentence: the user is still speaking, and you will be asked again as they say more. Emit only the steps that are already certain whatever they say next, such as opening the app they named, then stop. If nothing is certain yet, reply with just: wait
            - When the instruction is complete, or your actions will complete it, end with done.
            - Steps already taken were performed on earlier screens. Their numbers refer to those screens, not this one; the name in brackets is what was tapped. For a tap, ok means the touch was sent, not that it worked. Check the current screen before continuing. If the expected result is missing, try a different control or explain the problem. Never repeat a send, post, payment or deletion to check whether it worked.
        """.trimIndent()
    }

    fun userText(request: ModelRequest, coordinates: ModelCoordinates = ModelCoordinates.POINTS): String {
        val obs = request.observation
        val sb = StringBuilder()
        if (request.sentenceUnfinished) {
            sb.append("Instruction (unfinished, the user is still speaking): ").append(request.instruction).append('\n')
        } else {
            sb.append("Instruction: ").append(request.instruction).append('\n')
        }
        if (request.history.isEmpty()) {
            sb.append("Steps already taken: none\n")
        } else {
            sb.append("Steps already taken:\n")
            for (step in request.history) {
                val action = coordinates.fromScreen(step.action, obs.width, obs.height)
                val target = if (step.target.isEmpty()) "" else " (${step.target})"
                sb.append(ActionLine.format(action)).append(target).append(" -> ").append(step.outcome).append('\n')
            }
        }
        when (coordinates) {
            ModelCoordinates.POINTS -> sb.append("Screen: ").append(intStr(obs.width)).append('x').append(intStr(obs.height)).append(" px")
            ModelCoordinates.NORMALIZED_1000 -> sb.append("Screen: positions 0-1000 across and down")
        }
        if (obs.appBundleID.isNotEmpty()) sb.append(", app ").append(obs.appBundleID)
        if (obs.keyboardVisible) sb.append(", keyboard up")
        if (obs.elements.isEmpty()) {
            sb.append("\nElements: none")
        } else {
            sb.append("\nElements:")
            for (el in obs.elements) {
                val (cx, cy) = coordinates.fromScreen(el.centerX, el.centerY, obs.width, obs.height)
                sb.append('\n').append(el.index).append(' ').append(el.kind).append(quotedName(el))
                    .append(" at ").append(intStr(cx)).append(',').append(intStr(cy))
                if (el.kind == "Button" && el.label.isNotEmpty()) {
                    sb.append(buttonHint(el, obs))
                }
            }
        }
        return sb.toString()
    }

    private fun buttonHint(button: ScreenElement, screen: Observation): String {
        val x = button.centerX
        val y = button.centerY
        var hint = ""
        if ((x < screen.width / 3.0 || x > screen.width * 2.0 / 3.0) &&
            (y < screen.height / 3.0 || y > screen.height * 2.0 / 3.0)
        ) {
            val v = if (y < screen.height / 2.0) "top" else "bottom"
            val h = if (x < screen.width / 2.0) "left" else "right"
            hint = " [$v $h]"
        }
        val id = button.identifier
        val cleanId = id.substringAfterLast('/')
        if (cleanId.length <= 48 &&
            cleanId.lowercase().endsWith("button") &&
            !cleanId.equals(button.label, ignoreCase = true) &&
            cleanId.all { it.code < 128 && (it.isLetter() || it in "._-") }
        ) {
            hint += " id:$cleanId"
        }
        return hint
    }

    private fun quotedName(el: ScreenElement): String {
        val name = el.label.ifEmpty { el.identifier }
        if (name.isEmpty()) return ""
        return " \"" + name.replace("\"", "\\\"").replace("\n", " ") + "\""
    }

    private fun intStr(v: Double): String = if (v.isFinite()) round(v).toInt().toString() else "0"
}
