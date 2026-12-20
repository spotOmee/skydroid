package com.skydroid.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydroid.app.session.EngineMode
import com.skydroid.app.session.SessionController
import com.skydroid.app.session.SessionUiState
import com.skydroid.app.session.VoiceChoice
import com.skydroid.protocol.AgentPhase

@Composable
fun MainScreen(
    session: SessionController,
    state: SessionUiState,
    onOpenSettings: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
) {
    var voiceMenuOpen by remember { mutableStateOf(false) }
    var commandDraft by remember { mutableStateOf("") }
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SkydroidColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 18.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        // Header with Settings (always accessible — even while running!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Skydroid",
                    color = SkydroidColors.TextPrimary,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                )
                val subtitle = when {
                    state.isRunning || state.isStarting -> "${state.label} · ${state.activeModelName}"
                    state.needleReady -> "Ready offline with Needle 3"
                    else -> "Tap Talk, then leave the app and speak."
                }
                Text(
                    text = subtitle,
                    color = if (state.isRunning) SkydroidColors.Accent else SkydroidColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(SkydroidColors.SurfaceRaised),
            ) {
                Icon(Icons.Default.Settings, contentDescription = "Settings", tint = SkydroidColors.TextPrimary)
            }
        }

        Spacer(Modifier.height(16.dp))
        LevelBar(level = if (state.isRunning) state.level else 0f)
        Spacer(Modifier.height(16.dp))

        // Always-enabled Quick-Switch Bar (Inbuilt Needle 3 <-> Hybrid <-> Your API)
        QuickSwitchCard(
            state = state,
            onSelectMode = { mode ->
                if (!session.switchEngineMode(mode) && mode == EngineMode.BYO_API) {
                    onOpenSettings()
                }
            },
            onOpenModelPicker = onOpenModelPicker,
            onOpenVoiceMenu = { voiceMenuOpen = true },
            voiceMenuExpanded = voiceMenuOpen,
            onDismissVoiceMenu = { voiceMenuOpen = false },
            onSelectVoice = {
                session.switchVoiceChoice(it)
                voiceMenuOpen = false
            },
        )

        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!state.accessibilityEnabled || !state.micGranted || !state.overlayGranted || !state.notificationsGranted) {
                PermissionCard(
                    state = state,
                    onRequestMic = onRequestMic,
                    onRequestNotifications = onRequestNotifications,
                    onOpenAccessibility = onOpenAccessibility,
                    onOpenOverlaySettings = onOpenOverlaySettings,
                )
            }

            if (state.isRunning && state.phase == AgentPhase.CONFIRMING && state.countdown != null) {
                ConfirmBanner(
                    detail = state.heard,
                    seconds = state.countdown,
                    onCancel = { session.cancelConfirmation() },
                )
            }

            state.utterances.forEach { text ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SkydroidColors.Surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = text,
                        color = SkydroidColors.TextPrimary,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
            if (state.isRunning && state.heard.isNotBlank() && state.heard != state.utterances.lastOrNull()) {
                Text(
                    text = state.heard,
                    color = SkydroidColors.TextSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        if (state.problem.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = state.problem,
                color = SkydroidColors.Danger,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Quick text command bar (great for testing Needle 3 or quiet environments)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = commandDraft,
                onValueChange = { commandDraft = it },
                placeholder = { Text("Type a command…", fontSize = 14.sp) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = {
                    val cmd = commandDraft.trim()
                    if (cmd.isNotEmpty()) {
                        if (!state.isRunning) session.start(listening = false)
                        session.injectUtterance(cmd)
                        commandDraft = ""
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(SkydroidColors.SurfaceRaised),
            ) {
                Icon(Icons.Default.Send, contentDescription = "Run command", tint = SkydroidColors.Accent)
            }
        }

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                if (state.isRunning || state.isStarting) session.stop() else session.start(listening = true)
            },
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.isRunning || state.isStarting) SkydroidColors.Danger else SkydroidColors.Accent,
                contentColor = if (state.isRunning || state.isStarting) Color.White else Color(0xFF04131E),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
        ) {
            Icon(
                if (state.isRunning || state.isStarting) Icons.Default.Close else Icons.Default.PlayArrow,
                contentDescription = null,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    state.isStarting -> "Cancel"
                    state.isRunning -> "Stop"
                    else -> "Talk"
                },
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun QuickSwitchCard(
    state: SessionUiState,
    onSelectMode: (EngineMode) -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenVoiceMenu: () -> Unit,
    voiceMenuExpanded: Boolean,
    onDismissVoiceMenu: () -> Unit,
    onSelectVoice: (VoiceChoice) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SkydroidColors.Surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SkydroidColors.Background)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                EngineMode.entries.forEach { mode ->
                    val selected = state.engineMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) SkydroidColors.Accent else Color.Transparent)
                            .clickable { onSelectMode(mode) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = mode.shortTitle,
                            color = if (selected) Color(0xFF04131E) else SkydroidColors.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onOpenModelPicker() }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    Text("Action Model", color = SkydroidColors.TextSecondary, fontSize = 11.sp)
                    Text(
                        text = state.activeModelName,
                        color = SkydroidColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box {
                    TextButton(onClick = onOpenVoiceMenu) {
                        Text(
                            text = state.voiceChoice.title.substringBefore(" ("),
                            fontSize = 12.sp,
                            color = SkydroidColors.Accent,
                        )
                    }
                    DropdownMenu(expanded = voiceMenuExpanded, onDismissRequest = onDismissVoiceMenu) {
                        VoiceChoice.entries.forEach { vc ->
                            DropdownMenuItem(
                                text = { Text(vc.title) },
                                onClick = { onSelectVoice(vc) },
                            )
                        }
                    }
                }
            }
            Text(
                text = when {
                    state.isRunning -> "Live switching enabled — tap a mode anytime without stopping."
                    state.engineMode == EngineMode.NEEDLE3_OFFLINE -> "Default offline mode: zero data leaves your phone."
                    state.engineMode == EngineMode.HYBRID -> "Runs Needle 3 first; escalates to your API only when confidence is low."
                    else -> "Using your own API provider directly."
                },
                color = SkydroidColors.TextSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun PermissionCard(
    state: SessionUiState,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SkydroidColors.Surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Setup Checklist", color = SkydroidColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            PermissionRow("Screen Control (Accessibility)", state.accessibilityEnabled, "Enable", onOpenAccessibility)
            PermissionRow("Microphone", state.micGranted, "Allow", onRequestMic)
            PermissionRow("Notifications", state.notificationsGranted, "Allow", onRequestNotifications)
            PermissionRow("Floating Pill (optional)", state.overlayGranted, "Allow", onOpenOverlaySettings)
        }
    }
}

@Composable
private fun PermissionRow(title: String, granted: Boolean, action: String, onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = if (granted) SkydroidColors.TextSecondary else SkydroidColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (granted) {
            Icon(Icons.Default.CheckCircle, contentDescription = "Granted", tint = SkydroidColors.Success, modifier = Modifier.size(18.dp))
        } else {
            TextButton(onClick = onClick) { Text(action, color = SkydroidColors.Accent, fontSize = 12.sp) }
        }
    }
}

@Composable
private fun ConfirmBanner(detail: String, seconds: Int, onCancel: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF3A1F0A),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Confirming in ${seconds}s", color = SkydroidColors.Warning, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(detail, color = SkydroidColors.TextPrimary, fontSize = 13.sp)
            }
            TextButton(onClick = onCancel) {
                Text("Cancel", color = SkydroidColors.Warning, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun LevelBar(level: Float) {
    val animated by animateFloatAsState(targetValue = level.coerceIn(0f, 1f), animationSpec = tween(90), label = "level")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(SkydroidColors.SurfaceRaised),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animated.coerceAtLeast(0.02f))
                .height(6.dp)
                .clip(CircleShape)
                .background(SkydroidColors.Accent),
        )
    }
}
