package com.skydroid.app.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
    val p = LocalSkydroidPalette.current
    // Left -> Right: Your API (0) | Hybrid (1) | Needle 3 (2, default)
    val tabs = remember { listOf(EngineMode.BYO_API, EngineMode.HYBRID, EngineMode.NEEDLE3_OFFLINE) }
    val initialPage = remember { tabs.indexOf(state.engineMode).coerceAtLeast(2) }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    var commandDraft by remember { mutableStateOf("") }
    val talkInteraction = remember { MutableInteractionSource() }
    val gearInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(pagerState.currentPage) {
        val targetMode = tabs[pagerState.currentPage]
        if (state.engineMode != targetMode) {
            session.switchEngineMode(targetMode)
        }
    }

    LaunchedEffect(state.engineMode) {
        val targetIdx = tabs.indexOf(state.engineMode)
        if (targetIdx >= 0 && pagerState.currentPage != targetIdx) {
            pagerState.animateScrollToPage(
                page = targetIdx,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 460f),
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 18.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Skydroid",
                style = MaterialTheme.typography.headlineMedium,
                color = p.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = CircleShape,
                color = p.surface,
                shadowElevation = if (p.isDark) 0.dp else 1.dp,
                modifier = Modifier
                    .size(44.dp)
                    .pressScale(gearInteraction, 0.93f)
                    .border(0.5.dp, p.separator, CircleShape)
                    .clip(CircleShape)
                    .clickable(interactionSource = gearInteraction, indication = null, onClick = onOpenSettings),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = p.textPrimary, modifier = Modifier.size(20.dp))
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        LevelBar(level = if (state.isRunning) state.level else 0f)
        Spacer(Modifier.height(14.dp))

        AppleSegmentedControl(
            labels = tabs.map { it.shortTitle },
            selectedIndex = pagerState.currentPage,
            onSelect = { index ->
                scope.launch {
                    pagerState.animateScrollToPage(
                        page = index,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 480f),
                    )
                }
            },
        )

        Spacer(Modifier.height(14.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
                    shape = RoundedCornerShape(16.dp),
                    color = p.surface,
                    shadowElevation = if (p.isDark) 0.dp else 0.5.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = p.textPrimary,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
            if (state.isRunning && state.heard.isNotBlank() && state.heard != state.utterances.lastOrNull()) {
                Text(
                    text = state.heard,
                    color = p.accentText,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
        }

        if (state.problem.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = state.problem,
                color = p.danger,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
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
                placeholder = { Text("Command…", fontSize = 14.sp, color = p.textSecondary) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = CircleShape,
                color = p.surfaceRaised,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable {
                        val cmd = commandDraft.trim()
                        if (cmd.isNotEmpty()) {
                            if (!state.isRunning) session.start(listening = false)
                            session.injectUtterance(cmd)
                            commandDraft = ""
                        }
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = p.textPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                if (state.isRunning || state.isStarting) session.stop() else session.start(listening = true)
            },
            interactionSource = talkInteraction,
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.isRunning || state.isStarting) p.danger else p.accent,
                contentColor = if (state.isRunning || state.isStarting) Color.White else p.onAccent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .pressScale(talkInteraction, 0.97f),
        ) {
            Icon(
                if (state.isRunning || state.isStarting) Icons.Default.Close else Icons.Default.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    state.isStarting -> "Cancel"
                    state.isRunning -> "Stop"
                    else -> "Talk"
                },
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

/**
 * Apple HIG segmented pill control with critically damped sliding thumb & tactile press response.
 */
@Composable
fun AppleSegmentedControl(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    accentActiveText: Boolean = true,
) {
    val p = LocalSkydroidPalette.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = p.surfaceRaised,
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
        ) {
            val tabWidth = maxWidth / labels.size
            val offsetX by animateDpAsState(
                targetValue = tabWidth * selectedIndex,
                animationSpec = spring(dampingRatio = 0.9f, stiffness = 540f),
                label = "segThumb",
            )
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = p.segmentedThumb,
                shadowElevation = if (p.isDark) 0.dp else 2.dp,
                modifier = Modifier
                    .offset(x = offsetX)
                    .width(tabWidth)
                    .height(36.dp),
            ) {}
            Row(modifier = Modifier.fillMaxWidth()) {
                labels.forEachIndexed { idx, label ->
                    val selected = idx == selectedIndex
                    val interaction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .width(tabWidth)
                            .height(36.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .clickable(interactionSource = interaction, indication = null) { onSelect(idx) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = when {
                                selected && accentActiveText -> p.accentText
                                selected -> p.textPrimary
                                else -> p.textSecondary
                            },
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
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
    val p = LocalSkydroidPalette.current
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

    GroupedCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Your API", style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
            StatusChip(text = if (state.hasApiConfigured) "Connected" else "Setup", active = state.hasApiConfigured)
        }

        Spacer(Modifier.height(10.dp))
        val backends = listOf(
            ApiBackend.OPEN_ROUTER_AUTO to "OpenRouter",
            ApiBackend.CEREBRAS to "Cerebras",
            ApiBackend.GMI to "GMI",
            ApiBackend.CUSTOM to "Custom",
        )
        val activeIdx = backends.indexOfFirst { (b, _) ->
            state.apiBackend == b || (b == ApiBackend.OPEN_ROUTER_AUTO && state.apiBackend == ApiBackend.OPEN_ROUTER_MODEL)
        }.coerceAtLeast(0)
        AppleSegmentedControl(
            labels = backends.map { it.second },
            selectedIndex = activeIdx,
            accentActiveText = false,
            onSelect = { idx -> session.updateApiBackend(backends[idx].first) },
        )

        Spacer(Modifier.height(12.dp))
        if (isCustom) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = customLabel, onValueChange = { customLabel = it }, label = { Text("Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = customUrl, onValueChange = { customUrl = it }, label = { Text("Base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = customModel, onValueChange = { customModel = it }, label = { Text("Model ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = customKey, onValueChange = { customKey = it }, label = { Text("API Key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Screenshot", color = p.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = sendShot, onCheckedChange = { sendShot = it }, colors = skydroidSwitchColors())
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("0–1000 coords", color = p.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = norm1000, onCheckedChange = { norm1000 = it }, colors = skydroidSwitchColors())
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
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                ) { Text("Save Endpoint", fontWeight = FontWeight.SemiBold) }
            }
        } else if (activeProvider != null) {
            val saved = session.secretStore.get(activeProvider.secretName) != null
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(state.activeModelName, color = p.textPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (activeProvider == KeyProvider.OPEN_ROUTER) {
                    TextButton(onClick = onOpenModelPicker) { Text("Models", color = p.accentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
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
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = KeyProvider.cleaned(keyDraft) != null || saved,
                    shape = RoundedCornerShape(10.dp),
                    onClick = {
                        val k = KeyProvider.cleaned(keyDraft) ?: session.secretStore.get(activeProvider.secretName) ?: return@OutlinedButton
                        scope.launch { testFeedback = activeProvider.check(k).message }
                    },
                ) { Text("Test", color = p.textPrimary, fontSize = 13.sp) }
                Button(
                    enabled = KeyProvider.cleaned(keyDraft) != null,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    onClick = {
                        val k = KeyProvider.cleaned(keyDraft) ?: return@Button
                        session.secretStore.set(activeProvider.secretName, k)
                        session.notifySecretsChanged()
                        keyDraft = ""
                        testFeedback = "Saved"
                    },
                ) { Text("Save", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
            testFeedback?.let {
                Text(it, color = p.accentText, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }

        HairlineDivider()
        VoiceRow(state = state, onSelectVoice = { session.switchVoiceChoice(it) })
    }
}

@Composable
private fun HybridTabCard(
    session: SessionController,
    state: SessionUiState,
    onOpenModelPicker: () -> Unit,
) {
    val p = LocalSkydroidPalette.current
    GroupedCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Hybrid", style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
            StatusChip(text = if (state.hasApiConfigured) "Active" else "Needle 3 Only", active = state.hasApiConfigured)
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Confidence", color = p.textPrimary, fontSize = 14.sp)
            Text("${(state.hybridThreshold * 100).toInt()}%", color = p.accentText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = state.hybridThreshold,
            onValueChange = { session.updateHybridThreshold(it) },
            valueRange = 0.25f..0.90f,
            colors = SliderDefaults.colors(
                thumbColor = p.accent,
                activeTrackColor = p.accent,
                inactiveTrackColor = p.surfaceRaised,
            ),
        )
        HairlineDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenModelPicker() }
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Escalation Model", color = p.textPrimary, fontSize = 14.sp)
            Text(state.apiBackend.title, color = p.accentText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        HairlineDivider()
        VoiceRow(state = state, onSelectVoice = { session.switchVoiceChoice(it) })
    }
}

@Composable
private fun Needle3TabCard(
    session: SessionController,
    state: SessionUiState,
) {
    val p = LocalSkydroidPalette.current
    GroupedCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Needle 3", style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
            StatusChip(
                text = when {
                    state.needleReady -> "Ready"
                    state.needleInstalled -> "Installed"
                    else -> "Download"
                },
                active = state.needleReady || state.needleInstalled,
            )
        }
        if (state.whistleActive || state.mirageActive) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.whistleActive) StatusChip("Whistle", active = true)
                if (state.mirageActive) StatusChip("Mirage", active = true)
            }
        }
        HairlineDivider()
        VoiceRow(state = state, onSelectVoice = { session.switchVoiceChoice(it) })
    }
}

@Composable
private fun VoiceRow(
    state: SessionUiState,
    onSelectVoice: (VoiceChoice) -> Unit,
) {
    val p = LocalSkydroidPalette.current
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Voice", color = p.textPrimary, fontSize = 14.sp)
        Box {
            TextButton(onClick = { expanded = true }) {
                Text(state.voiceChoice.title, color = p.accentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
fun GroupedCard(content: @Composable () -> Unit) {
    val p = LocalSkydroidPalette.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = p.surface,
        shadowElevation = if (p.isDark) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, p.separator.copy(alpha = if (p.isDark) 0.7f else 0.55f), RoundedCornerShape(18.dp)),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
fun HairlineDivider() {
    val p = LocalSkydroidPalette.current
    HorizontalDivider(
        thickness = 0.5.dp,
        color = p.separator.copy(alpha = 0.7f),
        modifier = Modifier.padding(vertical = 4.dp),
    )
}

@Composable
fun StatusChip(text: String, active: Boolean) {
    val p = LocalSkydroidPalette.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (active) p.accentSoft else p.surfaceRaised,
    ) {
        Text(
            text = text,
            color = if (active) p.accentText else p.textSecondary,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun skydroidSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = LocalSkydroidPalette.current.accent,
    uncheckedThumbColor = Color.White,
    uncheckedTrackColor = LocalSkydroidPalette.current.separator,
    uncheckedBorderColor = Color.Transparent,
)

@Composable
private fun DynamicSetupChecklist(
    state: SessionUiState,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
) {
    val p = LocalSkydroidPalette.current
    val pending = buildList {
        if (!state.accessibilityEnabled) add(Triple("Accessibility", "Enable", onOpenAccessibility))
        if (!state.micGranted) add(Triple("Microphone", "Allow", onRequestMic))
        if (!state.notificationsGranted) add(Triple("Notifications", "Allow", onRequestNotifications))
        if (!state.overlayGranted) add(Triple("Floating Bubble", "Allow", onOpenOverlaySettings))
    }
    GroupedCard {
        Text("Setup Checklist", style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
        Spacer(Modifier.height(6.dp))
        pending.forEachIndexed { idx, (label, action, click) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, color = p.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = click) {
                    Text(action, color = p.accentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (idx < pending.lastIndex) HairlineDivider()
        }
    }
}

@Composable
private fun ConfirmBanner(detail: String, seconds: Int, onCancel: () -> Unit) {
    val p = LocalSkydroidPalette.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = p.warningSurface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, p.accent, RoundedCornerShape(16.dp)),
    ) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Confirming in ${seconds}s", color = p.accentText, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(detail, color = p.textPrimary, fontSize = 13.sp)
            }
            TextButton(onClick = onCancel) {
                Text("Cancel", color = p.accentText, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun LevelBar(level: Float) {
    val p = LocalSkydroidPalette.current
    val animated by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 80),
        label = "level",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(CircleShape)
            .background(p.surfaceRaised),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animated.coerceAtLeast(0.02f))
                .height(5.dp)
                .clip(CircleShape)
                .background(if (level > 0.02f) p.accent else p.textSecondary.copy(alpha = 0.45f)),
        )
    }
}
