package com.skydroid.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydroid.actionmodels.ModelCoordinates
import com.skydroid.app.security.KeyProvider
import com.skydroid.app.session.ApiBackend
import com.skydroid.app.session.AppPreferences
import com.skydroid.app.session.AppearanceMode
import com.skydroid.app.session.CustomEndpointConfig
import com.skydroid.app.session.EngineMode
import com.skydroid.app.session.SessionController
import com.skydroid.app.session.SessionUiState
import com.skydroid.offline.OfflinePack
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Standalone minimal Settings Dashboard (Apple HIG monochromatic palette):
 * - Light Mode (Default): Off-white + Apple Orange
 * - Dark Mode: True Black + Apple Green
 */
@Composable
fun SettingsScreen(
    session: SessionController,
    state: SessionUiState,
    onBack: () -> Unit,
    onOpenModelPicker: () -> Unit,
) {
    val p = LocalSkydroidPalette.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var showCountdownWarning by remember { mutableStateOf(false) }
    var pendingDeletePack by remember { mutableStateOf<OfflinePack?>(null) }
    var editingProvider by remember { mutableStateOf<KeyProvider?>(null) }
    var showCustomDialog by remember { mutableStateOf(false) }
    var showTapsDialog by remember { mutableStateOf(false) }
    val downloadProgress = remember { mutableStateMapOf<OfflinePack, Float>() }
    val packErrors = remember { mutableStateMapOf<OfflinePack, String>() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = p.textPrimary)
            }
            Text("Settings", style = MaterialTheme.typography.titleLarge, fontSize = 22.sp, color = p.textPrimary)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Appearance: Light (Off-white + Apple Orange) | Dark (Black + Apple Green) | System
            SettingsSection("Appearance") {
                val modes = AppearanceMode.entries
                val selectedIdx = modes.indexOf(state.appearanceMode).coerceAtLeast(0)
                AppleSegmentedControl(
                    labels = modes.map { it.title },
                    selectedIndex = selectedIdx,
                    onSelect = { idx ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        session.updateAppearanceMode(modes[idx])
                    },
                )
            }

            // Mode
            SettingsSection("Mode") {
                val modes = listOf(EngineMode.BYO_API, EngineMode.HYBRID, EngineMode.NEEDLE3_OFFLINE)
                modes.forEachIndexed { idx, mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.RadioButton) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                session.switchEngineMode(mode)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = mode.title,
                            color = p.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.engineMode == mode) {
                            Icon(Icons.Default.CheckCircle, contentDescription = "Active", tint = p.accent, modifier = Modifier.size(20.dp))
                        }
                    }
                    if (idx < modes.lastIndex) HairlineDivider()
                }
                if (state.engineMode == EngineMode.HYBRID) {
                    HairlineDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Confidence", color = p.textPrimary, fontSize = 13.sp)
                        Text("${(state.hybridThreshold * 100).toInt()}%", color = p.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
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
                }
            }

            // Offline Models: Download -> Use -> Active, Right-to-Left swipe triggers confirmed delete
            SettingsSection("Offline Models") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OfflinePack.entries.forEach { pack ->
                        val installed = when (pack) {
                            OfflinePack.NEEDLE3 -> state.needleInstalled
                            OfflinePack.WHISTLE -> state.whistleInstalled
                            OfflinePack.MIRAGE -> state.mirageInstalled
                        }
                        val active = when (pack) {
                            OfflinePack.NEEDLE3 -> state.needleActive
                            OfflinePack.WHISTLE -> state.whistleActive
                            OfflinePack.MIRAGE -> state.mirageActive
                        }
                        SwipeableOfflineModelCard(
                            pack = pack,
                            installed = installed,
                            active = active,
                            progress = downloadProgress[pack],
                            error = packErrors[pack],
                            onDownload = {
                                downloadProgress[pack] = 0f
                                packErrors.remove(pack)
                                scope.launch {
                                    val res = session.downloadOfflinePack(pack) { prog ->
                                        downloadProgress[pack] = prog
                                    }
                                    downloadProgress.remove(pack)
                                    if (res.isFailure) {
                                        packErrors[pack] = res.exceptionOrNull()?.message ?: "Download failed"
                                    }
                                }
                            },
                            onUse = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                session.activateOfflinePack(pack)
                            },
                            onRequestDelete = {
                                pendingDeletePack = pack
                            },
                        )
                    }
                }
            }

            // Floating Bubble with live resizable preview, drag handle, and +/- steppers
            SettingsSection("Floating Bubble") {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Floating Bubble", color = p.textPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(checked = state.overlayEnabled, onCheckedChange = { session.updateOverlayEnabled(it) }, colors = skydroidSwitchColors())
                }
                Spacer(Modifier.height(10.dp))
                ResizableBubblePreview(
                    scale = state.bubbleScale,
                    modeLabel = state.engineMode.shortTitle,
                    onScaleChange = { session.updateBubbleScale(it) },
                )
            }

            // API Keys
            SettingsSection("API Keys") {
                KeyProvider.entries.forEach { provider ->
                    val saved = session.secretStore.get(provider.secretName) != null
                    SettingsNavRow(
                        label = provider.title,
                        value = if (saved) "Saved" else "Add",
                        valueActive = saved,
                        onClick = { editingProvider = provider },
                    )
                    HairlineDivider()
                }
                val hasCustom = state.customEndpoint.baseUrl.isNotBlank()
                SettingsNavRow(
                    label = "Custom Endpoint",
                    value = if (hasCustom) "Saved" else "Add",
                    valueActive = hasCustom,
                    onClick = { showCustomDialog = true },
                )
                HairlineDivider()
                SettingsNavRow(
                    label = "Model Catalog",
                    value = "Browse",
                    valueActive = true,
                    onClick = onOpenModelPicker,
                )
            }

            // Safety: preserves 3-second RiskGate countdown guardrail.
            SettingsSection("Safety") {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Skip action countdowns", color = p.textPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = state.skipCountdowns,
                        onCheckedChange = { wantSkip ->
                            if (wantSkip) showCountdownWarning = true else session.updateSkipCountdowns(false)
                        },
                        colors = skydroidSwitchColors(),
                    )
                }
            }

            // Diagnostics
            SettingsSection("Diagnostics") {
                OutlinedButton(
                    onClick = { showTapsDialog = true },
                    shape = SkydroidShapes.button,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("Recent Taps (${session.log.recentTaps().size})", color = p.textPrimary)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    pendingDeletePack?.let { pack ->
        AlertDialog(
            onDismissRequest = { pendingDeletePack = null },
            containerColor = p.surface,
            shape = SkydroidShapes.dialog,
            title = { Text("Delete ${pack.title}?", color = p.textPrimary) },
            text = { Text("Removes downloaded model files (${pack.approxSizeLabel}).", color = p.textSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        packErrors.remove(pack)
                        session.deleteOfflinePack(pack)
                        pendingDeletePack = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Delete", color = p.dangerText, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeletePack = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Cancel", color = p.textPrimary) }
            },
        )
    }

    if (showCountdownWarning) {
        AlertDialog(
            onDismissRequest = { showCountdownWarning = false },
            containerColor = p.surface,
            shape = SkydroidShapes.dialog,
            title = { Text("Skip action countdowns?", color = p.textPrimary) },
            text = { Text("Actions can run immediately without the 3-second cancel window.", color = p.textSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        session.updateSkipCountdowns(true)
                        showCountdownWarning = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Skip", color = p.dangerText, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCountdownWarning = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Cancel", color = p.textPrimary) }
            },
        )
    }

    editingProvider?.let { provider ->
        KeyEditorDialog(provider = provider, session = session, onDismiss = { editingProvider = null })
    }

    if (showCustomDialog) {
        CustomEndpointDialog(
            initial = state.customEndpoint,
            onSave = { cfg, keyDraft ->
                session.updateCustomEndpoint(cfg, keyDraft)
                session.updateApiBackend(ApiBackend.CUSTOM)
                showCustomDialog = false
            },
            onDismiss = { showCustomDialog = false },
        )
    }

    if (showTapsDialog) {
        val taps = session.log.recentTaps()
        AlertDialog(
            onDismissRequest = { showTapsDialog = false },
            containerColor = p.surface,
            shape = SkydroidShapes.dialog,
            title = { Text("Recent Taps", color = p.textPrimary) },
            text = {
                if (taps.isEmpty()) {
                    Text("No recent taps", color = p.textSecondary)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        taps.forEachIndexed { idx, line ->
                            Text(line, fontSize = 12.sp, color = p.textPrimary)
                            if (idx < taps.lastIndex) HairlineDivider()
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showTapsDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Close", color = p.textPrimary) }
            },
            dismissButton = {
                if (taps.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            session.log.clearTaps()
                            showTapsDialog = false
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Clear", color = p.dangerText) }
                }
            },
        )
    }
}

@Composable
private fun SettingsNavRow(
    label: String,
    value: String,
    valueActive: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalSkydroidPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = p.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            color = if (valueActive) p.accentText else p.textSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = p.textSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    val p = LocalSkydroidPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = p.textSecondary,
            letterSpacing = 0.6.sp,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        GroupedCard {
            content()
        }
    }
}

/**
 * Offline model card with 1:1 right-to-left drag tracking, rubber-band damping,
 * threshold haptic tick, and confirmed deletion (left-to-right drag ignored).
 */
@Composable
private fun SwipeableOfflineModelCard(
    pack: OfflinePack,
    installed: Boolean,
    active: Boolean,
    progress: Float?,
    error: String?,
    onDownload: () -> Unit,
    onUse: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val p = LocalSkydroidPalette.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val deleteThresholdPx = with(density) { -96.dp.toPx() }
    val offsetX = remember(pack, installed) { Animatable(0f) }
    val dragProgress = (offsetX.value / deleteThresholdPx).coerceIn(0f, 1f)
    val useInteraction = remember { MutableInteractionSource() }
    var crossedThreshold by remember(pack, installed) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SkydroidShapes.field),
    ) {
        if (installed && offsetX.value < -2f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(p.danger)
                    .padding(end = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete ${pack.title}",
                    tint = Color.White,
                    modifier = Modifier.graphicsLayer {
                        val s = 0.85f + 0.15f * dragProgress
                        scaleX = s
                        scaleY = s
                        alpha = 0.35f + 0.65f * dragProgress
                    },
                )
            }
        }

        Surface(
            shape = SkydroidShapes.field,
            color = p.surfaceRaised,
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(installed, progress) {
                    if (!installed || progress != null) return@pointerInput
                    val velocityTracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            crossedThreshold = false
                            velocityTracker.resetTracking()
                        },
                        onDragEnd = {
                            val vx = velocityTracker.calculateVelocity().x
                            val shouldDelete = offsetX.value <= deleteThresholdPx || (offsetX.value < -24f && vx <= -650f)
                            scope.launch {
                                offsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(dampingRatio = 0.8f, stiffness = 420f),
                                    initialVelocity = vx,
                                )
                            }
                            if (shouldDelete) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onRequestDelete()
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                offsetX.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 420f))
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val candidate = offsetX.value + dragAmount
                            if (candidate <= 0f) {
                                change.consume()
                                val over = candidate - deleteThresholdPx
                                val damped = if (over < 0f) {
                                    deleteThresholdPx + (over * 0.32f)
                                } else {
                                    candidate
                                }
                                val nowCrossed = damped <= deleteThresholdPx
                                if (nowCrossed && !crossedThreshold) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                crossedThreshold = nowCrossed
                                scope.launch { offsetX.snapTo(damped) }
                            } else if (offsetX.value != 0f) {
                                scope.launch { offsetX.snapTo(0f) }
                            }
                        },
                    )
                },
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(pack.title, color = p.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = (-0.2).sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(pack.roleLabel, color = p.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            Text("·", color = p.textSecondary, fontSize = 11.sp)
                            Text(pack.approxSizeLabel, color = p.textSecondary, fontSize = 11.sp)
                        }
                    }

                    when {
                        progress != null -> {
                            Text("${(progress * 100).toInt()}%", color = p.accentText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        active -> {
                            Surface(shape = SkydroidShapes.chip, color = p.accentSoft) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = p.accent, modifier = Modifier.size(14.dp))
                                    Text("Active", color = p.accentText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        installed -> {
                            Button(
                                onClick = onUse,
                                interactionSource = useInteraction,
                                shape = SkydroidShapes.chip,
                                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                                modifier = Modifier.heightIn(min = 48.dp).pressScale(useInteraction, 0.95f),
                            ) {
                                Text("Use", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        else -> {
                            OutlinedButton(
                                onClick = onDownload,
                                shape = SkydroidShapes.chip,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Download", color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = p.accent,
                        trackColor = p.separator,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
                if (!error.isNullOrBlank()) {
                    Text(
                        text = error,
                        color = p.dangerText,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
    }
}

@Composable
private fun ResizableBubblePreview(
    scale: Float,
    modeLabel: String,
    onScaleChange: (Float) -> Unit,
) {
    val p = LocalSkydroidPalette.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    var liveScale by remember(scale) { mutableFloatStateOf(scale) }
    val pct = (liveScale * 100f).roundToInt()
    val canShrink = liveScale > AppPreferences.MIN_BUBBLE_SCALE + 0.01f
    val canGrow = liveScale < AppPreferences.MAX_BUBBLE_SCALE - 0.01f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SkydroidShapes.field)
            .background(p.background)
            .padding(top = 16.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape((24f * liveScale).dp),
            color = p.bubbleFill,
            shadowElevation = if (p.isDark) 0.dp else 4.dp,
            modifier = Modifier.border(
                width = (1f * liveScale).dp,
                color = p.accent,
                shape = RoundedCornerShape((24f * liveScale).dp),
            ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = (14f * liveScale).dp, vertical = (8f * liveScale).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((8f * liveScale).dp),
            ) {
                Text("Listening", color = p.bubbleText, fontSize = (13f * liveScale).sp, fontWeight = FontWeight.Medium)
                Surface(shape = RoundedCornerShape((12f * liveScale).dp), color = p.accentSoft) {
                    Text(
                        text = modeLabel,
                        color = p.accentText,
                        fontSize = (11f * liveScale).sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = (8f * liveScale).dp, vertical = (3f * liveScale).dp),
                    )
                }
                Surface(shape = RoundedCornerShape((12f * liveScale).dp), color = p.danger) {
                    Text(
                        text = "Stop",
                        color = Color.White,
                        fontSize = (11f * liveScale).sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = (10f * liveScale).dp, vertical = (3f * liveScale).dp),
                    )
                }
            }
        }

        // Subtle interactive resize drag handle directly underneath.
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .semantics { contentDescription = "Drag vertically to resize Floating Bubble" }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { onScaleChange(liveScale) },
                        onDragCancel = { onScaleChange(liveScale) },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val deltaDp = dragAmount / density.density
                            liveScale = (liveScale + deltaDp / 160f)
                                .coerceIn(AppPreferences.MIN_BUBBLE_SCALE, AppPreferences.MAX_BUBBLE_SCALE)
                            onScaleChange(liveScale)
                        },
                    )
                }
                .padding(horizontal = 44.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(42.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(p.handleBar),
            )
        }

        // Accessible single-pointer alternative to dragging (WCAG 2.2 AA).
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = if (canShrink) p.surfaceRaised else p.surface,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        enabled = canShrink,
                        role = Role.Button,
                        onClickLabel = "Decrease bubble size",
                    ) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val next = (liveScale - 0.1f).coerceIn(AppPreferences.MIN_BUBBLE_SCALE, AppPreferences.MAX_BUBBLE_SCALE)
                        liveScale = next
                        onScaleChange(next)
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "−",
                        color = if (canShrink) p.textPrimary else p.textSecondary.copy(alpha = 0.45f),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            Text(
                text = "$pct%",
                color = p.textSecondary,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.width(48.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Surface(
                shape = CircleShape,
                color = if (canGrow) p.surfaceRaised else p.surface,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        enabled = canGrow,
                        role = Role.Button,
                        onClickLabel = "Increase bubble size",
                    ) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val next = (liveScale + 0.1f).coerceIn(AppPreferences.MIN_BUBBLE_SCALE, AppPreferences.MAX_BUBBLE_SCALE)
                        liveScale = next
                        onScaleChange(next)
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "+",
                        color = if (canGrow) p.textPrimary else p.textSecondary.copy(alpha = 0.45f),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun KeyEditorDialog(provider: KeyProvider, session: SessionController, onDismiss: () -> Unit) {
    val p = LocalSkydroidPalette.current
    val scope = rememberCoroutineScope()
    val hasSaved = session.secretStore.get(provider.secretName) != null
    var draft by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        shape = SkydroidShapes.dialog,
        title = { Text("${provider.title} Key", color = p.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it; feedback = null; failed = false },
                    label = { Text(if (hasSaved) "New key" else "API key") },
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !testing && (KeyProvider.cleaned(draft) != null || hasSaved),
                        shape = SkydroidShapes.chip,
                        modifier = Modifier.heightIn(min = 48.dp),
                        onClick = {
                            val key = KeyProvider.cleaned(draft) ?: session.secretStore.get(provider.secretName) ?: return@OutlinedButton
                            testing = true
                            feedback = null
                            scope.launch {
                                val res = provider.check(key)
                                failed = res != KeyProvider.Check.ACCEPTED
                                feedback = res.message
                                testing = false
                            }
                        },
                    ) { Text(if (testing) "Testing…" else "Test", color = p.textPrimary) }
                    if (hasSaved) {
                        TextButton(
                            onClick = {
                                session.secretStore.remove(provider.secretName)
                                session.notifySecretsChanged()
                                onDismiss()
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Remove", color = p.dangerText) }
                    }
                }
                feedback?.let {
                    Text(
                        text = it,
                        fontSize = 12.sp,
                        color = if (failed) p.dangerText else p.accentText,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = KeyProvider.cleaned(draft) != null,
                shape = SkydroidShapes.chip,
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = {
                    val cleaned = KeyProvider.cleaned(draft) ?: return@Button
                    session.secretStore.set(provider.secretName, cleaned)
                    session.notifySecretsChanged()
                    onDismiss()
                },
            ) { Text("Save", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Cancel", color = p.textPrimary) }
        },
    )
}

@Composable
private fun CustomEndpointDialog(
    initial: CustomEndpointConfig,
    onSave: (CustomEndpointConfig, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalSkydroidPalette.current
    var label by remember { mutableStateOf(initial.label) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var model by remember { mutableStateOf(initial.model) }
    var apiKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var sendScreenshot by remember { mutableStateOf(initial.sendsScreenshot) }
    var norm1000 by remember { mutableStateOf(initial.coordinates == ModelCoordinates.NORMALIZED_1000) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        shape = SkydroidShapes.dialog,
        title = { Text("Custom Endpoint", color = p.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label") },
                    singleLine = true,
                    shape = SkydroidShapes.field,
                    colors = skydroidTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL") },
                    singleLine = true,
                    shape = SkydroidShapes.field,
                    colors = skydroidTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Model ID") },
                    singleLine = true,
                    shape = SkydroidShapes.field,
                    colors = skydroidTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key") },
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
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Screenshot", modifier = Modifier.weight(1f), fontSize = 13.sp, color = p.textPrimary)
                    Switch(checked = sendScreenshot, onCheckedChange = { sendScreenshot = it }, colors = skydroidSwitchColors())
                }
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("0–1000 coords", modifier = Modifier.weight(1f), fontSize = 13.sp, color = p.textPrimary)
                    Switch(checked = norm1000, onCheckedChange = { norm1000 = it }, colors = skydroidSwitchColors())
                }
            }
        },
        confirmButton = {
            Button(
                enabled = baseUrl.isNotBlank() && model.isNotBlank(),
                shape = SkydroidShapes.chip,
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = {
                    onSave(
                        CustomEndpointConfig(
                            label = label.ifBlank { model },
                            baseUrl = baseUrl.trim(),
                            model = model.trim(),
                            sendsScreenshot = sendScreenshot,
                            coordinates = if (norm1000) ModelCoordinates.NORMALIZED_1000 else ModelCoordinates.POINTS,
                        ),
                        apiKey.ifBlank { null },
                    )
                },
            ) { Text("Save", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Cancel", color = p.textPrimary) }
        },
    )
}
