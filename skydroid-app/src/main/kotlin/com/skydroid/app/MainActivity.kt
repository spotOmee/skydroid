package com.skydroid.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skydroid.app.ui.MainScreen
import com.skydroid.app.ui.ModelPickerSheet
import com.skydroid.app.ui.SettingsScreen
import com.skydroid.app.ui.SkydroidTheme

class MainActivity : ComponentActivity() {
    private val session get() = (application as SkydroidApplication).session

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SkydroidTheme {
                val state by session.state.collectAsStateWithLifecycle()
                var showingSettings by remember { mutableStateOf(false) }
                var showingModelPicker by remember { mutableStateOf(false) }

                val micLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { _ ->
                    session.refreshPermissionsAndModels()
                }
                val notifLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { _ ->
                    session.refreshPermissionsAndModels()
                }

                LaunchedEffect(Unit) {
                    session.refreshPermissionsAndModels()
                    if (intent?.action == Intent.ACTION_ASSIST && state.accessibilityEnabled && state.micGranted) {
                        session.start()
                    }
                }

                when {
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
                        onOpenAccessibility = {
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                        onOpenOverlaySettings = {
                            startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName"),
                                ),
                            )
                        },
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
    }
}
