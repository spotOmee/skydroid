package com.skydroid.app.accessibility

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings

/**
 * Resolves app names to launch intents and dispatches standard Android quick intents.
 */
object IntentDispatcher {
    private val aliases = mapOf(
        "x" to listOf("com.twitter.android"),
        "twitter" to listOf("com.twitter.android"),
        "calculator" to listOf("com.google.android.calculator", "com.android.calculator2", "com.sec.android.app.popupcalculator"),
        "clock" to listOf("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage"),
        "settings" to listOf("com.android.settings"),
        "maps" to listOf("com.google.android.apps.maps"),
        "chrome" to listOf("com.android.chrome"),
        "camera" to listOf("com.android.camera2", "com.google.android.GoogleCamera"),
        "youtube" to listOf("com.google.android.youtube"),
        "messages" to listOf("com.google.android.apps.messaging", "com.android.mms"),
        "chatgpt" to listOf("com.openai.chatgpt"),
        "translate" to listOf("com.google.android.apps.translate"),
        "google translate" to listOf("com.google.android.apps.translate"),
    )

    fun launchApp(context: Context, nameOrPackage: String): Boolean {
        val pm = context.packageManager
        val cleaned = nameOrPackage.trim()
        if (cleaned.isEmpty()) return false

        // Direct package name match.
        pm.getLaunchIntentForPackage(cleaned)?.let {
            return startIntent(context, it)
        }

        // Common alias lookup.
        aliases[cleaned.lowercase()]?.forEach { pkg ->
            pm.getLaunchIntentForPackage(pkg)?.let { return startIntent(context, it) }
        }

        // Installed launcher app label matching (exact first, then contains).
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(query, PackageManager.MATCH_ALL)
        val exact = apps.firstOrNull {
            it.loadLabel(pm).toString().equals(cleaned, ignoreCase = true)
        }
        val partial = exact ?: apps.firstOrNull {
            val label = it.loadLabel(pm).toString()
            label.contains(cleaned, ignoreCase = true) || cleaned.contains(label, ignoreCase = true)
        }
        val pkg = partial?.activityInfo?.packageName ?: return false
        val launch = pm.getLaunchIntentForPackage(pkg) ?: return false
        return startIntent(context, launch)
    }

    fun dispatchSystemIntent(context: Context, kind: String, value: String, extra: String = ""): Boolean {
        val intent = when (kind.lowercase()) {
            "settings_wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "settings_bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "settings_display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "search_web" -> Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, value)
            "alarm" -> parseAlarmIntent(value)
            "timer" -> parseTimerIntent(value)
            "dial", "call" -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(value)}"))
            "compose_post" -> Intent(Intent.ACTION_VIEW, Uri.parse("https://x.com/compose/post"))
                .setPackage("com.twitter.android")
                .takeIf { it.resolveActivity(context.packageManager) != null }
                ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://x.com/compose/post"))
            "url" -> Intent(Intent.ACTION_VIEW, Uri.parse(value))
            else -> return false
        }
        return startIntent(context, intent)
    }

    private fun parseAlarmIntent(raw: String): Intent {
        val m = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm)?""", RegexOption.IGNORE_CASE).find(raw)
        var hour = m?.groupValues?.get(1)?.toIntOrNull() ?: 8
        val min = m?.groupValues?.get(2)?.toIntOrNull() ?: 0
        val mer = m?.groupValues?.get(3)?.lowercase().orEmpty()
        if (mer == "pm" && hour in 1..11) hour += 12
        if (mer == "am" && hour == 12) hour = 0
        return Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            .putExtra(AlarmClock.EXTRA_MINUTES, min.coerceIn(0, 59))
            .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
    }

    private fun parseTimerIntent(raw: String): Intent {
        val m = Regex("""(\d+)\s*(h|hr|hour|hours|m|min|minute|minutes|s|sec|second|seconds)?""", RegexOption.IGNORE_CASE).find(raw)
        val num = m?.groupValues?.get(1)?.toIntOrNull() ?: 60
        val unit = m?.groupValues?.get(2)?.lowercase().orEmpty()
        val seconds = when {
            unit.startsWith("h") -> num * 3600
            unit.startsWith("m") -> num * 60
            else -> num
        }
        return Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(1))
            .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
    }

    private fun startIntent(context: Context, intent: Intent): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: Throwable) {
        false
    }
}
