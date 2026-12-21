package com.skydroid.app.ui

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
    val reducedMotion = LocalReducedMotion.current
    val haptics = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    // Left -> Right: Your API (0) | Hybrid (1) | Needle 3 (2, default)
    val tabs = remember { listOf(EngineMode.BYO_API, EngineMode.HYBRID, EngineMode.NEEDLE3_OFFLINE) }
    val initialPage = remember { tabs.indexOf(state.engineMode).coerceAtLeast(2) }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    var commandDraft by remember { mutableStateOf("") }
    val talkInteraction = remember { MutableInteractionSource() }
    val sendInteraction = remember { MutableInteractionSource() }
    val gearInteraction = remember { MutableInteractionSource() }

    val sendCommand: () -> Unit = {
        val cmd = commandDraft.trim()
        if (cmd.isNotEmpty()) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            if (!state.isRunning) session.start(listening = false)
            session.injectUtterance(cmd)
            commandDraft = ""
            keyboard?.hide()
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        val targetMode = tabs[pagerState.currentPage]
        if (state.engineMode != targetMode) {
            session.switchEngineMode(targetMode)
        }
    }

    LaunchedEffect(state.engineMode) {
        val targetIdx = tabs.indexOf(state.engineMode)
        if (targetIdx >= 0 && pagerState.currentPage != targetIdx) {
            if (reducedMotion) {
                pagerState.scrollToPage(targetIdx)
            } else {
                pagerState.animateScrollToPage(
                    page = targetIdx,
                    animationSpec = SkydroidMotion.PagerSpring,
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Skydroid",
                style = MaterialTheme.typography.headlineMedium,
                color = p.textPrimary,
                modifier = Modifier.weight(1f),
            )
            if (state.isRunning || state.isStarting) {
                LivePhaseBadge(label = state.label, isError = state.phase == AgentPhase.ERROR)
            }
            Surface(
                shape = CircleShape,
                color = p.surface,
                shadowElevation = if (p.isDark) 0.dp else 1.dp,
                modifier = Modifier
                    .size(48.dp)
                    .pressScale(gearInteraction, 0.93f)
                    .border(0.5.dp, p.separator, CircleShape)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = gearInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onOpenSettings,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Settings",
                        tint = p.textPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        LevelBar(level = if (state.isRunning) state.level else 0f)
        Spacer(Modifier.height(12.dp))

        AppleSegmentedControl(
            labels = tabs.map { it.shortTitle },
            selectedIndex = pagerState.currentPage,
            onSelect = { index ->
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                scope.launch {
                    if (reducedMotion) {
                        pagerState.scrollToPage(index)
                    } else {
                        pagerState.animateScrollToPage(
                            page = index,
                            animationSpec = SkydroidMotion.PagerSpring,
                        )
                    }
                }
            },
        )

        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .animateContentSize()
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
                    onCancel = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        session.cancelConfirmation()
                    },
                )
            }

            if (state.utterances.isEmpty() && !(state.isRunning && state.heard.isNotBlank())) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (state.isRunning) p.accent else p.separator),
                    )
                    Text(
                        text = if (state.isRunning) state.label else "Ready",
                        color = p.textSecondary,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            } else {
                state.utterances.forEach { text ->
                    Surface(
                        shape = SkydroidShapes.card,
                        color = p.surface,
                        shadowElevation = if (p.isDark) 0.dp else 0.5.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(0.5.dp, p.separator.copy(alpha = 0.45f), SkydroidShapes.card),
                    ) {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = p.textPrimary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                    }
                }
                if (state.isRunning && state.heard.isNotBlank() && state.heard != state.utterances.lastOrNull()) {
                    Text(
                        text = state.heard,
                        color = p.accentText,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .padding(horizontal = 6.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }

        if (state.problem.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = SkydroidShapes.field,
                color = p.dangerSoft,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = p.dangerText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = state.problem,
                        color = p.dangerText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        val canSend = commandDraft.isNotBlank()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = commandDraft,
                onValueChange = { commandDraft = it },
                placeholder = { Text("Command", fontSize = 15.sp, color = p.textSecondary) },
                singleLine = true,
                shape = SkydroidShapes.field,
                colors = skydroidTextFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendCommand() }),
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = CircleShape,
                color = if (canSend) p.accent else p.surfaceRaised,
                modifier = Modifier
                    .size(48.dp)
                    .pressScale(sendInteraction, 0.93f)
                    .clip(CircleShape)
                    .clickable(
                        enabled = canSend,
                        interactionSource = sendInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = sendCommand,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send command",
                        tint = if (canSend) p.onAccent else p.textSecondary.copy(alpha = 0.55f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        val isActive = state.isRunning || state.isStarting
        Button(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (isActive) session.stop() else session.start(listening = true)
            },
            interactionSource = talkInteraction,
            shape = SkydroidShapes.card,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isActive) p.danger else p.accent,
                contentColor = if (isActive) Color.White else p.onAccent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .pressScale(talkInteraction, 0.97f),
        ) {
            Icon(
                imageVector = if (isActive) Icons.Default.Close else Icons.Default.PlayArrow,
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

@Composable
private fun LivePhaseBadge(label: String, isError: Boolean) {
    val p = LocalSkydroidPalette.current
    Surface(
        shape = CircleShape,
        color = if (isError) p.dangerSoft else p.accentSoft,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (isError) p.danger else p.accent),
            )
            Text(
                text = label,
                color = if (isError) p.dangerText else p.accentText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/**
 * Apple HIG segmented pill control with 48dp hit height, sliding thumb, and Tab semantics.
 */
@Composable
fun AppleSegmentedControl(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    accentActiveText: Boolean = true,
) {
    val p = LocalSkydroidPalette.current
    val reducedMotion = LocalReducedMotion.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = p.surfaceRaised,
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
        ) {
            val tabWidth = maxWidth / labels.size
            val offsetX by animateDpAsState(
                targetValue = tabWidth * selectedIndex,
                animationSpec = if (reducedMotion) {
                    tween(0)
                } else {
                    spring(dampingRatio = 0.9f, stiffness = 540f)
                },
                label = "segThumb",
            )
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = p.segmentedThumb,
                shadowElevation = if (p.isDark) 0.dp else 2.dp,
                modifier = Modifier
                    .offset(x = offsetX)
                    .width(tabWidth)
                    .height(40.dp),
            ) {}
            Row(modifier = Modifier.fillMaxWidth()) {
                labels.forEachIndexed { idx, label ->
                    val selected = idx == selectedIndex
                    val interaction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .width(tabWidth)
                            .height(40.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .selectable(
                                selected = selected,
                                interactionSource = interaction,
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelect(idx) },
                            ),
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
                            overflow = TextOverflow.Ellipsis,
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
    var showKey by remember(state.apiBackend) { mutableStateOf(false) }
    var testing by remember(state.apiBackend) { mutableStateOf(false) }
    var testFeedback by remember(state.apiBackend) { mutableStateOf<String?>(null) }
    var testFailed by remember(state.apiBackend) { mutableStateOf(false) }
    var customLabel by remember(state.customEndpoint.label) { mutableStateOf(state.customEndpoint.label) }
    var customUrl by remember(state.customEndpoint.baseUrl) { mutableStateOf(state.customEndpoint.baseUrl) }
    var customModel by remember(state.customEndpoint.model) { mutableStateOf(state.customEndpoint.model) }
    var customKey by remember { mutableStateOf("") }
    var showCustomKey by remember { mutableStateOf(false) }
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
                OutlinedTextField(
                    value = customLabel,
                    onValueChange = { customLabel = it },
                    label = { Text("Label") },
                    singleLine = true,
                    shape = SkydroidShapes.field,
                    colors = skydroidTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it },
                    label = { Text("Base URL") },
                    singleLine = true,
                    shape = SkydroidShapes.field,
                    colors = skydroidTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = customModel,
                    onValueChange = { customModel = it },
                    label = { Text("Model ID") },
                    singleLine = true,
                    shape = SkydroidShapes.field,
                    colors = skydroidTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = customKey,
                    onValueChange = { customKey = it },
                    label = { Text("API Key") },
                    visualTransformation = if (showCustomKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showCustomKey = !showCustomKey }) {
                            Text(if (showCustomKey) "Hide" else "Show", color = p.accentText, fontSize = 12.sp)
                        }
                    },
                    singleLine = true,
                    shape = SkydroidShapes.field,
                    colors = skydroidTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Screenshot", color = p.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = sendShot, onCheckedChange = { sendShot = it }, colors = skydroidSwitchColors())
                }
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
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
                    shape = SkydroidShapes.button,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) { Text("Save Endpoint", fontWeight = FontWeight.SemiBold) }
            }
        } else if (activeProvider != null) {
            val saved = session.secretStore.get(activeProvider.secretName) != null
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = state.activeModelName,
                    color = p.textPrimary,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (activeProvider == KeyProvider.OPEN_ROUTER) {
                    TextButton(
                        onClick = onOpenModelPicker,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Models", color = p.accentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            OutlinedTextField(
                value = keyDraft,
                onValueChange = { keyDraft = it; testFeedback = null; testFailed = false },
                label = { Text(if (saved) "Replace Key" else "${activeProvider.title} Key") },
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    TextButton(onClick = { showKey = !showKey }) {
                        Text(if (showKey) "Hide" else "Show", color = p.accentText, fontSize = 12.sp)
                    }
                },
                singleLine = true,
                shape = SkydroidShapes.field,
                colors = skydroidTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !testing && (KeyProvider.cleaned(keyDraft) != null || saved),
                    shape = SkydroidShapes.chip,
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        val k = KeyProvider.cleaned(keyDraft) ?: session.secretStore.get(activeProvider.secretName) ?: return@OutlinedButton
                        testing = true
                        testFeedback = null
                        scope.launch {
                            val result = activeProvider.check(k)
                            testFailed = result != KeyProvider.Check.ACCEPTED
                            testFeedback = result.message
                            testing = false
                        }
                    },
                ) { Text(if (testing) "Testing…" else "Test", color = p.textPrimary, fontSize = 13.sp) }
                Button(
                    enabled = KeyProvider.cleaned(keyDraft) != null,
                    shape = SkydroidShapes.chip,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    onClick = {
                        val k = KeyProvider.cleaned(keyDraft) ?: return@Button
                        session.secretStore.set(activeProvider.secretName, k)
                        session.notifySecretsChanged()
                        keyDraft = ""
                        testFailed = false
                        testFeedback = "Saved"
                    },
                ) { Text("Save", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
            testFeedback?.let {
                Text(
                    text = it,
                    color = if (testFailed) p.dangerText else p.accentText,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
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
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClick = onOpenModelPicker),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Escalation Model", color = p.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(state.apiBackend.title, color = p.accentText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = p.textSecondary,
                modifier = Modifier.size(18.dp),
            )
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
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.DropdownList) { expanded = true },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Voice", color = p.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Box {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.voiceChoice.title, color = p.accentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = p.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                containerColor = p.surface,
            ) {
                VoiceChoice.entries.forEach { vc ->
                    DropdownMenuItem(
                        text = { Text(vc.title, color = p.textPrimary) },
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
        shape = SkydroidShapes.card,
        color = p.surface,
        shadowElevation = if (p.isDark) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, p.separator.copy(alpha = if (p.isDark) 0.7f else 0.55f), SkydroidShapes.card),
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
        shape = SkydroidShapes.chip,
        color = if (active) p.accentSoft else p.surfaceRaised,
    ) {
        Text(
            text = text,
            color = if (active) p.accentText else p.textSecondary,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Setup Checklist", style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
            StatusChip(text = "${pending.size} left", active = false)
        }
        Spacer(Modifier.height(6.dp))
        pending.forEachIndexed { idx, (label, action, click) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = click),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(p.accent),
                )
                Spacer(Modifier.width(10.dp))
                Text(label, color = p.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Text(action, color = p.accentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = p.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (idx < pending.lastIndex) HairlineDivider()
        }
    }
}

@Composable
private fun ConfirmBanner(detail: String, seconds: Int, onCancel: () -> Unit) {
    val p = LocalSkydroidPalette.current
    val progress = (seconds / 3f).coerceIn(0f, 1f)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = p.warningSurface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, p.accent, RoundedCornerShape(16.dp))
            .semantics { liveRegion = LiveRegionMode.Assertive },
    ) {
        Column {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = p.accentText,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Running in ${seconds}s",
                        color = p.accentText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                    if (detail.isNotBlank()) {
                        Text(detail, color = p.textPrimary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel", color = p.accentText, fontWeight = FontWeight.Bold)
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                color = p.accent,
                trackColor = p.accentSoft,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
            )
        }
    }
}

@Composable
private fun LevelBar(level: Float) {
    val p = LocalSkydroidPalette.current
    val reducedMotion = LocalReducedMotion.current
    val animated by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else SkydroidMotion.LevelTweenMs),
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
                .background(if (level > 0.02f) p.accent else p.separator),
        )
    }
}
