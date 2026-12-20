package com.skydroid.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydroid.actionmodels.ModelCoordinates
import com.skydroid.app.security.KeyProvider
import com.skydroid.app.session.ApiBackend
import com.skydroid.app.session.AppPreferences
import com.skydroid.app.session.CustomEndpointConfig
import com.skydroid.app.session.EngineMode
import com.skydroid.app.session.SessionController
import com.skydroid.app.session.SessionUiState
import com.skydroid.offline.OfflinePack
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Standalone minimal Settings Dashboard (no verbose gray explanatory subtitles).
 */
@Composable
fun SettingsScreen(
    session: SessionController,
    state: SessionUiState,
    onBack: () -> Unit,
    onOpenModelPicker: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var showCountdownWarning by remember { mutableStateOf(false) }
    var editingProvider by remember { mutableStateOf<KeyProvider?>(null) }
    var showCustomDialog by remember { mutableStateOf(false) }
    var showTapsDialog by remember { mutableStateOf(false) }
    val downloadProgress = remember { mutableStateMapOf<OfflinePack, Float>() }
    val packErrors = remember { mutableStateMapOf<OfflinePack, String>() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SkydroidColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = SkydroidColors.TextPrimary)
            }
            Text("Settings", color = SkydroidColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Engine Mode (left -> right: Your API | Hybrid | Needle 3)
            SectionCard("Mode") {
                listOf(EngineMode.BYO_API, EngineMode.HYBRID, EngineMode.NEEDLE3_OFFLINE).forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { session.switchEngineMode(mode) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(mode.title, color = SkydroidColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        if (state.engineMode == mode) {
                            Icon(Icons.Default.CheckCircle, contentDescription = "Active", tint = SkydroidColors.Accent, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                if (state.engineMode == EngineMode.HYBRID) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Confidence", color = SkydroidColors.TextPrimary, fontSize = 13.sp)
                        Text("${(state.hybridThreshold * 100).toInt()}%", color = SkydroidColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = state.hybridThreshold,
                        onValueChange = { session.updateHybridThreshold(it) },
                        valueRange = 0.25f..0.90f,
                    )
                }
            }

            // Functional Offline Model Manager: Download -> Use -> Active, Right-to-Left Swipe Deletes
            SectionCard("Offline Models") {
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
                                    val res = session.downloadOfflinePack(pack) { p ->
                                        downloadProgress[pack] = p
                                    }
                                    downloadProgress.remove(pack)
                                    if (res.isFailure) {
                                        packErrors[pack] = res.exceptionOrNull()?.message ?: "Failed"
                                    }
                                }
                            },
                            onUse = { session.activateOfflinePack(pack) },
                            onDelete = {
                                packErrors.remove(pack)
                                session.deleteOfflinePack(pack)
                            },
                        )
                    }
                }
            }

            // Floating Bubble with interactive resize drag handle directly underneath
            SectionCard("Floating Bubble") {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Floating Bubble", color = SkydroidColors.TextPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(checked = state.overlayEnabled, onCheckedChange = { session.updateOverlayEnabled(it) })
                }
                Spacer(Modifier.height(10.dp))
                ResizableBubblePreview(
                    scale = state.bubbleScale,
                    modeLabel = state.engineMode.shortTitle,
                    onScaleChange = { session.updateBubbleScale(it) },
                )
            }

            // API Keys
            SectionCard("API Keys") {
                KeyProvider.entries.forEach { provider ->
                    val saved = session.secretStore.get(provider.secretName) != null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingProvider = provider }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(provider.title, color = SkydroidColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text(
                            if (saved) "Saved" else "Add",
                            color = if (saved) SkydroidColors.Success else SkydroidColors.Accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showCustomDialog = true }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Custom Endpoint", color = SkydroidColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(
                        if (state.customEndpoint.baseUrl.isNotBlank()) "Saved" else "Add",
                        color = if (state.customEndpoint.baseUrl.isNotBlank()) SkydroidColors.Success else SkydroidColors.Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenModelPicker() }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Model Catalog", color = SkydroidColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text("Browse", color = SkydroidColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // Safety — preserves 3-second RiskGate countdown guardrail!
            SectionCard("Safety") {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Skip action countdowns", color = SkydroidColors.TextPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = state.skipCountdowns,
                        onCheckedChange = { wantSkip ->
                            if (wantSkip) showCountdownWarning = true else session.updateSkipCountdowns(false)
                        },
                    )
                }
            }

            // Diagnostics
            SectionCard("Diagnostics") {
                OutlinedButton(onClick = { showTapsDialog = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Recent Taps (${session.log.recentTaps().size})")
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showCountdownWarning) {
        AlertDialog(
            onDismissRequest = { showCountdownWarning = false },
            title = { Text("Skip action countdowns?") },
            text = { Text("Actions can execute immediately without the 3-second cancel window.") },
            confirmButton = {
                TextButton(onClick = {
                    session.updateSkipCountdowns(true)
                    showCountdownWarning = false
                }) { Text("Skip", color = SkydroidColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showCountdownWarning = false }) { Text("Cancel") }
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
            title = { Text("Recent Taps") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (taps.isEmpty()) Text("Empty")
                    else taps.forEach { Text(it, fontSize = 12.sp) }
                }
            },
            confirmButton = { TextButton(onClick = { showTapsDialog = false }) { Text("Close") } },
            dismissButton = {
                if (taps.isNotEmpty()) {
                    TextButton(onClick = {
                        session.log.clearTaps()
                        showTapsDialog = false
                    }) { Text("Clear", color = SkydroidColors.Danger) }
                }
            },
        )
    }
}

/**
 * Offline model card supporting:
 * - Download -> Use -> Active states
 * - Right-to-left swipe: delete downloaded model files and reset to Downloadable
 * - Left-to-right swipe: strictly disabled / ignored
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
    onDelete: () -> Unit,
) {
    val density = LocalDensity.current
    val deleteThresholdPx = with(density) { -96.dp.toPx() }
    var rawOffset by remember(pack, installed) { mutableFloatStateOf(0f) }
    val animatedOffset by animateFloatAsState(targetValue = rawOffset, label = "swipeOffset")

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp)),
    ) {
        // Delete backdrop revealed ONLY on right-to-left swipe when installed
        if (installed && animatedOffset < -4f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color(0xFF991B1B))
                    .padding(end = 18.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color.White)
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = SkydroidColors.SurfaceRaised,
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(animatedOffset.roundToInt(), 0) }
                .pointerInput(installed, progress) {
                    if (!installed || progress != null) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (rawOffset <= deleteThresholdPx) {
                                onDelete()
                            }
                            rawOffset = 0f
                        },
                        onDragCancel = { rawOffset = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            val next = rawOffset + dragAmount
                            // Right-to-left only; left-to-right strictly ignored (clamped <= 0f).
                            if (next <= 0f) {
                                change.consume()
                                rawOffset = next.coerceAtLeast(deleteThresholdPx * 1.4f)
                            } else {
                                rawOffset = 0f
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
                        Text(pack.title, color = SkydroidColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(pack.roleLabel, color = SkydroidColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            Text("·", color = SkydroidColors.TextPrimary, fontSize = 11.sp)
                            Text(pack.approxSizeLabel, color = SkydroidColors.TextPrimary, fontSize = 11.sp)
                        }
                    }

                    when {
                        progress != null -> {
                            Text("${(progress * 100).toInt()}%", color = SkydroidColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        active -> {
                            Surface(shape = RoundedCornerShape(10.dp), color = Color(0x264ADE80)) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SkydroidColors.Success, modifier = Modifier.size(14.dp))
                                    Text("Active", color = SkydroidColors.Success, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        installed -> {
                            Button(
                                onClick = onUse,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SkydroidColors.Accent, contentColor = Color(0xFF04131E)),
                            ) {
                                Text("Use", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        else -> {
                            OutlinedButton(onClick = onDownload, shape = RoundedCornerShape(10.dp)) {
                                Text("Download", color = SkydroidColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                if (progress != null) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
                if (!error.isNullOrBlank()) {
                    Text(error, color = SkydroidColors.Danger, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

/**
 * Interactive preview of the **Floating Bubble** with a subtle drag handle underneath.
 * Dragging the handle up/down smoothly resizes the bubble and persists `bubbleScale`.
 */
@Composable
private fun ResizableBubblePreview(
    scale: Float,
    modeLabel: String,
    onScaleChange: (Float) -> Unit,
) {
    val density = LocalDensity.current
    var liveScale by remember(scale) { mutableFloatStateOf(scale) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SkydroidColors.Background)
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Bubble preview matching OverlayPillController proportions
        Surface(
            shape = RoundedCornerShape((24f * liveScale).dp),
            color = Color(0xE80D1320),
            modifier = Modifier.border(
                width = (1.2f * liveScale).dp,
                color = SkydroidColors.Accent,
                shape = RoundedCornerShape((24f * liveScale).dp),
            ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = (14f * liveScale).dp, vertical = (8f * liveScale).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((8f * liveScale).dp),
            ) {
                Text("Listening", color = Color.White, fontSize = (13f * liveScale).sp)
                Surface(shape = RoundedCornerShape((12f * liveScale).dp), color = SkydroidColors.AccentSoft) {
                    Text(
                        text = modeLabel,
                        color = SkydroidColors.Accent,
                        fontSize = (11f * liveScale).sp,
                        modifier = Modifier.padding(horizontal = (8f * liveScale).dp, vertical = (3f * liveScale).dp),
                    )
                }
                Surface(shape = RoundedCornerShape((12f * liveScale).dp), color = Color(0xFFB91C1C)) {
                    Text(
                        text = "Stop",
                        color = Color.White,
                        fontSize = (11f * liveScale).sp,
                        modifier = Modifier.padding(horizontal = (10f * liveScale).dp, vertical = (3f * liveScale).dp),
                    )
                }
            }
        }

        // Subtle interactive resize drag handle directly underneath the bubble
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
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
                .padding(horizontal = 40.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(42.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color(0x99CBD5E1)),
            )
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SkydroidColors.Surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, color = SkydroidColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

@Composable
private fun KeyEditorDialog(provider: KeyProvider, session: SessionController, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val hasSaved = session.secretStore.get(provider.secretName) != null
    var draft by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${provider.title} Key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it; feedback = null },
                    label = { Text(if (hasSaved) "New key" else "API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !testing && (KeyProvider.cleaned(draft) != null || hasSaved),
                        onClick = {
                            val key = KeyProvider.cleaned(draft) ?: session.secretStore.get(provider.secretName) ?: return@OutlinedButton
                            testing = true
                            scope.launch {
                                feedback = provider.check(key).message
                                testing = false
                            }
                        },
                    ) { Text(if (testing) "Testing…" else "Test") }
                    if (hasSaved) {
                        TextButton(onClick = {
                            session.secretStore.remove(provider.secretName)
                            session.notifySecretsChanged()
                            onDismiss()
                        }) { Text("Remove", color = SkydroidColors.Danger) }
                    }
                }
                feedback?.let { Text(it, fontSize = 12.sp, color = SkydroidColors.Accent) }
            }
        },
        confirmButton = {
            Button(
                enabled = KeyProvider.cleaned(draft) != null,
                onClick = {
                    val cleaned = KeyProvider.cleaned(draft) ?: return@Button
                    session.secretStore.set(provider.secretName, cleaned)
                    session.notifySecretsChanged()
                    onDismiss()
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CustomEndpointDialog(
    initial: CustomEndpointConfig,
    onSave: (CustomEndpointConfig, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var label by remember { mutableStateOf(initial.label) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var model by remember { mutableStateOf(initial.model) }
    var apiKey by remember { mutableStateOf("") }
    var sendScreenshot by remember { mutableStateOf(initial.sendsScreenshot) }
    var norm1000 by remember { mutableStateOf(initial.coordinates == ModelCoordinates.NORMALIZED_1000) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom Endpoint") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label") }, singleLine = true)
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL") }, singleLine = true)
                OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model ID") }, singleLine = true)
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API Key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Screenshot", modifier = Modifier.weight(1f), fontSize = 13.sp)
                    Switch(checked = sendScreenshot, onCheckedChange = { sendScreenshot = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("0–1000 coords", modifier = Modifier.weight(1f), fontSize = 13.sp)
                    Switch(checked = norm1000, onCheckedChange = { norm1000 = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = baseUrl.isNotBlank() && model.isNotBlank(),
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
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
