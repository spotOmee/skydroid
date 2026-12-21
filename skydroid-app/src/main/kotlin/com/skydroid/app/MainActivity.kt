package com.skydroid.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skydroid.app.session.AppearanceMode
import com.skydroid.app.session.EngineMode
import com.skydroid.app.ui.MainScreen
import com.skydroid.app.ui.ModelPickerSheet
import com.skydroid.app.ui.OnboardingScreen
import com.skydroid.app.ui.SettingsScreen
import com.skydroid.app.ui.SkydroidTheme

private enum class PermissionStep {
    ACCESSIBILITY,
    MICROPHONE,
    NOTIFICATIONS,
    OVERLAY,
}

class MainActivity : ComponentActivity() {
    private val session get() = (application as SkydroidApplication).session

    private var permissionQueue = ArrayDeque<PermissionStep>()
    private var waitingForSettingsStep = false
    private var launchMicPrompt: (() -> Unit)? = null
    private var launchNotifPrompt: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by session.state.collectAsStateWithLifecycle()
            val useDarkBars = when (state.appearanceMode) {
                AppearanceMode.LIGHT -> false
                AppearanceMode.DARK -> true
                AppearanceMode.SYSTEM -> isSystemInDarkTheme()
            }
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !useDarkBars
                controller.isAppearanceLightNavigationBars = !useDarkBars
            }

            SkydroidTheme(appearanceMode = state.appearanceMode) {
                var showingSettings by remember { mutableStateOf(false) }
                var showingModelPicker by remember { mutableStateOf(false) }

                BackHandler(enabled = showingSettings && !showingModelPicker) {
                    showingSettings = false
                }

                val micLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { _ ->
                    session.refreshPermissionsAndModels()
                    advancePermissionQueue()
                }
                val notifLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { _ ->
                    session.refreshPermissionsAndModels()
                    advancePermissionQueue()
                }

                launchMicPrompt = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                launchNotifPrompt = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        advancePermissionQueue()
                    }
                }

                LaunchedEffect(Unit) {
                    session.refreshPermissionsAndModels()
                    if (intent?.action == Intent.ACTION_ASSIST && state.accessibilityEnabled && state.micGranted) {
                        session.start()
                    }
                }

                when {
                    !state.onboardingCompleted -> OnboardingScreen(
                        onSelectMode = { mode: EngineMode ->
                            session.completeOnboarding(mode)
                            startSequentialPermissions()
                        },
                    )
                    showingSettings -> SettingsScreen(
                        session = session,
                        state = state,
                        onBack = { showingSettings = false },
                        onOpenModelPicker = { showingModelPicker = true },
                    )
                    else -> MainScreen(
                        session = session,
                        state = state,
                        onOpenSettings = { showingSettings = true },
                        onOpenModelPicker = { showingModelPicker = true },
                        onRequestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        onRequestNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onOpenAccessibility = { openAccessibilitySettings() },
                        onOpenOverlaySettings = { openOverlaySettings() },
                    )
                }

                if (showingModelPicker) {
                    ModelPickerSheet(
                        session = session,
                        state = state,
                        onDismiss = { showingModelPicker = false },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        session.refreshPermissionsAndModels()
        if (waitingForSettingsStep) {
            waitingForSettingsStep = false
            advancePermissionQueue()
        }
    }

    private fun startSequentialPermissions() {
        session.refreshPermissionsAndModels()
        val s = session.state.value
        permissionQueue.clear()
        if (!s.accessibilityEnabled) permissionQueue.addLast(PermissionStep.ACCESSIBILITY)
        if (!s.micGranted) permissionQueue.addLast(PermissionStep.MICROPHONE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !s.notificationsGranted) {
            permissionQueue.addLast(PermissionStep.NOTIFICATIONS)
        }
        if (!s.overlayGranted) permissionQueue.addLast(PermissionStep.OVERLAY)
        advancePermissionQueue()
    }

    private fun advancePermissionQueue() {
        val next = permissionQueue.removeFirstOrNull() ?: return
        val s = session.state.value
        when (next) {
            PermissionStep.ACCESSIBILITY -> {
                if (s.accessibilityEnabled) advancePermissionQueue()
                else {
                    waitingForSettingsStep = true
                    openAccessibilitySettings()
                }
            }
            PermissionStep.MICROPHONE -> {
                if (s.micGranted) advancePermissionQueue()
                else launchMicPrompt?.invoke()
            }
            PermissionStep.NOTIFICATIONS -> {
                if (s.notificationsGranted || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    advancePermissionQueue()
                } else {
                    launchNotifPrompt?.invoke()
                }
            }
            PermissionStep.OVERLAY -> {
                if (s.overlayGranted) advancePermissionQueue()
                else {
                    waitingForSettingsStep = true
                    openOverlaySettings()
                }
            }
        }
    }

    private fun openAccessibilitySettings() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun openOverlaySettings() {
        startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName"),
            ),
        )
    }
}
