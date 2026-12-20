package com.skydroid.app.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydroid.actionmodels.ModelCoordinates
import com.skydroid.app.security.KeyProvider
import com.skydroid.app.session.ApiBackend
import com.skydroid.app.session.CustomEndpointConfig
import com.skydroid.app.session.EngineMode
import com.skydroid.app.session.SessionController
import com.skydroid.app.session.SessionUiState
import com.skydroid.app.session.VoiceChoice
import com.skydroid.protocol.AgentPhase
import kotlinx.coroutines.launch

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
    // Left -> Right order: Your API (0) | Hybrid (1) | Needle 3 (2, default)
    val tabs = remember { listOf(EngineMode.BYO_API, EngineMode.HYBRID, EngineMode.NEEDLE3_OFFLINE) }
    val initialPage = remember { tabs.indexOf(state.engineMode).coerceAtLeast(2) }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    var commandDraft by remember { mutableStateOf("") }

    // Sync swipe -> EngineMode
    LaunchedEffect(pagerState.currentPage) {
        val targetMode = tabs[pagerState.currentPage]
        if (state.engineMode != targetMode) {
            session.switchEngineMode(targetMode)
        }
    }

    // Sync external mode change (e.g. from Settings or Floating Bubble) -> pager
    LaunchedEffect(state.engineMode) {
        val targetIdx = tabs.indexOf(state.engineMode)
        if (targetIdx >= 0 && pagerState.currentPage != targetIdx) {
            pagerState.animateScrollToPage(targetIdx)
        }
    }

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
        // Minimal Header + standalone Settings Gear
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Skydroid",
                color = SkydroidColors.TextPrimary,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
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

        Spacer(Modifier.height(14.dp))
        LevelBar(level = if (state.isRunning) state.level else 0f)
        Spacer(Modifier.height(14.dp))

        // Apple-style sliding 3-tab top navigation: Your API | Hybrid | Needle 3
        AppleSegmentedTabs(
            tabs = tabs,
            selectedIndex = pagerState.currentPage,
            onSelect = { index ->
                scope.launch { pagerState.animateScrollToPage(index) }
            },
        )

        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Smooth horizontal swipe pager between Your API, Hybrid, and Needle 3 views
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
                pageSpacing = 12.dp,
                verticalAlignment = Alignment.Top,
            ) { page ->
                when (tabs[page]) {
                    EngineMode.BYO_API -> YourApiTabCard(
                        session = session,
                        state = state,
                        onOpenModelPicker = onOpenModelPicker,
                    )
                    EngineMode.HYBRID -> HybridTabCard(
                        session = session,
                        state = state,
                        onOpenModelPicker = onOpenModelPicker,
                    )
                    EngineMode.NEEDLE3_OFFLINE -> Needle3TabCard(
                        session = session,
                        state = state,
                    )
                }
            }

            // Dynamic Setup Checklist — strictly shows ungranted items, hides completely when done.
            if (!state.allPermissionsGranted) {
                DynamicSetupChecklist(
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
                    color = SkydroidColors.Accent,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 6.dp),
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

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = commandDraft,
                onValueChange = { commandDraft = it },
                placeholder = { Text("Command…", fontSize = 14.sp) },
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
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = SkydroidColors.Accent)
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
private fun AppleSegmentedTabs(
    tabs: List<EngineMode>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SkydroidColors.Surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
        ) {
            val tabWidth = maxWidth / tabs.size
            val offsetX by animateDpAsState(
                targetValue = tabWidth * selectedIndex,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "tabThumb",
            )
            Box(
                modifier = Modifier
                    .offset(x = offsetX)
                    .width(tabWidth)
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SkydroidColors.Accent),
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { idx, mode ->
                    val selected = idx == selectedIndex
                    Box(
                        modifier = Modifier
                            .width(tabWidth)
                            .height(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(idx) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = mode.shortTitle,
                            color = if (selected) Color(0xFF04131E) else SkydroidColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YourApiTabCard(
    session: SessionController,
    state: SessionUiState,
    onOpenModelPicker: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val isCustom = state.apiBackend == ApiBackend.CUSTOM
    val activeProvider = when (state.apiBackend) {
        ApiBackend.OPEN_ROUTER_AUTO, ApiBackend.OPEN_ROUTER_MODEL -> KeyProvider.OPEN_ROUTER
        ApiBackend.CEREBRAS -> KeyProvider.CEREBRAS
        ApiBackend.GMI -> KeyProvider.GMI
        ApiBackend.CUSTOM -> null
    }
    var keyDraft by remember(state.apiBackend) { mutableStateOf("") }
    var testFeedback by remember(state.apiBackend) { mutableStateOf<String?>(null) }
    var customLabel by remember(state.customEndpoint.label) { mutableStateOf(state.customEndpoint.label) }
    var customUrl by remember(state.customEndpoint.baseUrl) { mutableStateOf(state.customEndpoint.baseUrl) }
    var customModel by remember(state.customEndpoint.model) { mutableStateOf(state.customEndpoint.model) }
    var customKey by remember { mutableStateOf("") }
    var sendShot by remember(state.customEndpoint.sendsScreenshot) { mutableStateOf(state.customEndpoint.sendsScreenshot) }
    var norm1000 by remember(state.customEndpoint.coordinates) {
        mutableStateOf(state.customEndpoint.coordinates == ModelCoordinates.NORMALIZED_1000)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SkydroidColors.Surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Your API", color = SkydroidColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                StatusChip(
                    text = if (state.hasApiConfigured) "Connected" else "Setup",
                    active = state.hasApiConfigured,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(
                    ApiBackend.OPEN_ROUTER_AUTO to "OpenRouter",
                    ApiBackend.CEREBRAS to "Cerebras",
                    ApiBackend.GMI to "GMI",
                    ApiBackend.CUSTOM to "Custom",
                ).forEach { (backend, label) ->
                    val selected = state.apiBackend == backend ||
                        (backend == ApiBackend.OPEN_ROUTER_AUTO && state.apiBackend == ApiBackend.OPEN_ROUTER_MODEL)
                    FilterChip(
                        selected = selected,
                        onClick = { session.updateApiBackend(backend) },
                        label = { Text(label, fontSize = 11.sp, maxLines = 1) },
                    )
                }
            }

            if (isCustom) {
                OutlinedTextField(value = customLabel, onValueChange = { customLabel = it }, label = { Text("Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = customUrl, onValueChange = { customUrl = it }, label = { Text("Base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = customModel, onValueChange = { customModel = it }, label = { Text("Model ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = customKey, onValueChange = { customKey = it }, label = { Text("API Key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Screenshot", color = SkydroidColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(checked = sendShot, onCheckedChange = { sendShot = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("0–1000 coords", color = SkydroidColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(checked = norm1000, onCheckedChange = { norm1000 = it })
                }
                Button(
                    enabled = customUrl.isNotBlank() && customModel.isNotBlank(),
                    onClick = {
                        session.updateCustomEndpoint(
                            CustomEndpointConfig(
                                label = customLabel.ifBlank { customModel },
                                baseUrl = customUrl.trim(),
                                model = customModel.trim(),
                                sendsScreenshot = sendShot,
                                coordinates = if (norm1000) ModelCoordinates.NORMALIZED_1000 else ModelCoordinates.POINTS,
                            ),
                            customKey.ifBlank { null },
                        )
                        customKey = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Save Endpoint") }
            } else if (activeProvider != null) {
                val saved = session.secretStore.get(activeProvider.secretName) != null
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(state.activeModelName, color = SkydroidColors.TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (activeProvider == KeyProvider.OPEN_ROUTER) {
                        TextButton(onClick = onOpenModelPicker) { Text("Models", color = SkydroidColors.Accent, fontSize = 12.sp) }
                    }
                }
                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it; testFeedback = null },
                    label = { Text(if (saved) "Replace Key" else "${activeProvider.title} Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = KeyProvider.cleaned(keyDraft) != null || saved,
                        onClick = {
                            val k = KeyProvider.cleaned(keyDraft) ?: session.secretStore.get(activeProvider.secretName) ?: return@OutlinedButton
                            scope.launch { testFeedback = activeProvider.check(k).message }
                        },
                    ) { Text("Test", fontSize = 12.sp) }
                    Button(
                        enabled = KeyProvider.cleaned(keyDraft) != null,
                        onClick = {
                            val k = KeyProvider.cleaned(keyDraft) ?: return@Button
                            session.secretStore.set(activeProvider.secretName, k)
                            session.notifySecretsChanged()
                            keyDraft = ""
                            testFeedback = "Saved"
                        },
                    ) { Text("Save", fontSize = 12.sp) }
                }
                testFeedback?.let {
                    Text(it, color = SkydroidColors.Accent, fontSize = 12.sp)
                }
            }

            VoiceRow(state = state, onSelectVoice = { session.switchVoiceChoice(it) })
        }
    }
}

@Composable
private fun HybridTabCard(
    session: SessionController,
    state: SessionUiState,
    onOpenModelPicker: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SkydroidColors.Surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Hybrid", color = SkydroidColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                StatusChip(
                    text = if (state.hasApiConfigured) "Active" else "Needle 3 Only",
                    active = state.hasApiConfigured,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Confidence", color = SkydroidColors.TextPrimary, fontSize = 14.sp)
                Text("${(state.hybridThreshold * 100).toInt()}%", color = SkydroidColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = state.hybridThreshold,
                onValueChange = { session.updateHybridThreshold(it) },
                valueRange = 0.25f..0.90f,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenModelPicker() },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Escalation Model", color = SkydroidColors.TextPrimary, fontSize = 14.sp)
                Text(state.apiBackend.title, color = SkydroidColors.Accent, fontSize = 13.sp, maxLines = 1)
            }
            VoiceRow(state = state, onSelectVoice = { session.switchVoiceChoice(it) })
        }
    }
}

@Composable
private fun Needle3TabCard(
    session: SessionController,
    state: SessionUiState,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SkydroidColors.Surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Needle 3", color = SkydroidColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                StatusChip(
                    text = when {
                        state.needleReady -> "Ready"
                        state.needleInstalled -> "Installed"
                        else -> "Not Downloaded"
                    },
                    active = state.needleReady || state.needleInstalled,
                )
            }
            if (state.whistleActive || state.mirageActive) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.whistleActive) StatusChip("Whistle", active = true)
                    if (state.mirageActive) StatusChip("Mirage", active = true)
                }
            }
            VoiceRow(state = state, onSelectVoice = { session.switchVoiceChoice(it) })
        }
    }
}

@Composable
private fun VoiceRow(
    state: SessionUiState,
    onSelectVoice: (VoiceChoice) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Voice", color = SkydroidColors.TextPrimary, fontSize = 14.sp)
        Box {
            TextButton(onClick = { expanded = true }) {
                Text(state.voiceChoice.title, color = SkydroidColors.Accent, fontSize = 13.sp)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                VoiceChoice.entries.forEach { vc ->
                    DropdownMenuItem(
                        text = { Text(vc.title) },
                        onClick = {
                            onSelectVoice(vc)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusChip(text: String, active: Boolean) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (active) Color(0x264ADE80) else SkydroidColors.SurfaceRaised,
    ) {
        Text(
            text = text,
            color = if (active) SkydroidColors.Success else SkydroidColors.TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun DynamicSetupChecklist(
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
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Setup Checklist", color = SkydroidColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            if (!state.accessibilityEnabled) {
                PendingPermissionRow("Accessibility", "Enable", onOpenAccessibility)
            }
            if (!state.micGranted) {
                PendingPermissionRow("Microphone", "Allow", onRequestMic)
            }
            if (!state.notificationsGranted) {
                PendingPermissionRow("Notifications", "Allow", onRequestNotifications)
            }
            if (!state.overlayGranted) {
                PendingPermissionRow("Floating Bubble", "Allow", onOpenOverlaySettings)
            }
        }
    }
}

@Composable
private fun PendingPermissionRow(title: String, action: String, onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = SkydroidColors.TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = onClick) { Text(action, color = SkydroidColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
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
