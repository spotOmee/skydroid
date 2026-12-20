package com.skydroid.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydroid.actionmodels.ModelCoordinates
import com.skydroid.app.security.KeyProvider
import com.skydroid.app.session.ApiBackend
import com.skydroid.app.session.CustomEndpointConfig
import com.skydroid.app.session.EngineMode
import com.skydroid.app.session.SessionController
import com.skydroid.app.session.SessionUiState
import com.skydroid.offline.OfflineModelManager
import com.skydroid.offline.OfflinePack
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    session: SessionController,
    state: SessionUiState,
    onBack: () -> Unit,
    onOpenModelPicker: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showCountdownWarning by remember { mutableStateOf(false) }
    var editingProvider by remember { mutableStateOf<KeyProvider?>(null) }
    var showCustomDialog by remember { mutableStateOf(false) }
    var showTapsDialog by remember { mutableStateOf(false) }
    val downloadProgress = remember { mutableStateMapOf<OfflinePack, Float>() }
    val packMessages = remember { mutableStateMapOf<OfflinePack, String>() }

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
            SectionCard("Engine Mode (Live Switchable)") {
                EngineMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { session.switchEngineMode(mode) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(mode.title, color = SkydroidColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text(
                                when (mode) {
                                    EngineMode.NEEDLE3_OFFLINE -> "Default · On-device, zero network calls"
                                    EngineMode.HYBRID -> "Needle 3 first, escalates to your API on low confidence"
                                    EngineMode.BYO_API -> "Routes directly to your selected cloud or local API"
                                },
                                color = SkydroidColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        if (state.engineMode == mode) {
                            Icon(Icons.Default.CheckCircle, contentDescription = "Active", tint = SkydroidColors.Accent)
                        }
                    }
                }
                if (state.engineMode == EngineMode.HYBRID) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Hybrid API fallback below ${(state.hybridThreshold * 100).toInt()}% Needle 3 confidence",
                        color = SkydroidColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                    Slider(
                        value = state.hybridThreshold,
                        onValueChange = { session.updateHybridThreshold(it) },
                        valueRange = 0.25f..0.90f,
                    )
                }
            }

            SectionCard("Offline Models (Cactus Compute)") {
                OfflinePack.entries.forEach { pack ->
                    val installed = if (pack == OfflinePack.NEEDLE3) true else OfflineModelManager.isInstalled(context, pack)
                    val prog = downloadProgress[pack]
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${pack.title} · ${pack.approxSizeLabel}", color = SkydroidColors.TextPrimary, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                Text(pack.subtitle, color = SkydroidColors.TextSecondary, fontSize = 12.sp)
                            }
                            if (pack.bundled) {
                                Text(if (state.needleReady) "Ready" else "Bundled", color = SkydroidColors.Success, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            } else if (installed) {
                                TextButton(onClick = {
                                    OfflineModelManager.delete(context, pack)
                                    session.refreshPermissionsAndModels()
                                }) { Text("Delete", color = SkydroidColors.Danger, fontSize = 12.sp) }
                            } else {
                                TextButton(
                                    enabled = prog == null,
                                    onClick = {
                                        downloadProgress[pack] = 0f
                                        packMessages.remove(pack)
                                        scope.launch {
                                            val res = OfflineModelManager.download(context, pack) { p ->
                                                downloadProgress[pack] = p
                                            }
                                            downloadProgress.remove(pack)
                                            if (res.isSuccess) {
                                                session.needleEngine.reloadExtraPacks()
                                                packMessages[pack] = "Installed & verified."
                                            } else {
                                                packMessages[pack] = res.exceptionOrNull()?.message ?: "Download failed"
                                            }
                                            session.refreshPermissionsAndModels()
                                        }
                                    },
                                ) { Text("Download", color = SkydroidColors.Accent, fontSize = 12.sp) }
                            }
                        }
                        if (prog != null) {
                            LinearProgressIndicator(progress = { prog }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                        packMessages[pack]?.let {
                            Text(it, color = SkydroidColors.TextSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }

            SectionCard("Your API Backends") {
                ApiBackend.entries.forEach { backend ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (backend == ApiBackend.OPEN_ROUTER_MODEL) {
                                    onOpenModelPicker()
                                } else if (backend == ApiBackend.CUSTOM) {
                                    showCustomDialog = true
                                } else {
                                    session.updateApiBackend(backend)
                                }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(backend.title, color = SkydroidColors.TextPrimary, fontSize = 14.sp)
                            if (backend == ApiBackend.CUSTOM && state.customEndpoint.baseUrl.isNotBlank()) {
                                Text("${state.customEndpoint.label} · ${state.customEndpoint.model}", color = SkydroidColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                        if (state.apiBackend == backend) {
                            Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = SkydroidColors.Accent)
                        }
                    }
                }
            }

            SectionCard("API Keys (Android Keystore Encrypted)") {
                KeyProvider.entries.forEach { provider ->
                    val saved = session.secretStore.get(provider.secretName) != null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingProvider = provider }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(provider.title, color = SkydroidColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(provider.subtitle, color = SkydroidColors.TextSecondary, fontSize = 12.sp)
                        }
                        Text(
                            if (saved) "Saved" else "Add",
                            color = if (saved) SkydroidColors.Success else SkydroidColors.Accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            SectionCard("Overlay & Safety") {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Floating status pill", color = SkydroidColors.TextPrimary, fontSize = 14.sp)
                        Text("Compact pill with live Needle 3 ↔ API switch", color = SkydroidColors.TextSecondary, fontSize = 12.sp)
                    }
                    Switch(checked = state.overlayEnabled, onCheckedChange = { session.updateOverlayEnabled(it) })
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Skip action countdowns", color = SkydroidColors.TextPrimary, fontSize = 14.sp)
                        Text(
                            if (state.skipCountdowns) "Actions run immediately without a 3 s warning."
                            else "Gives you 3 seconds to cancel risky actions.",
                            color = SkydroidColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    Switch(
                        checked = state.skipCountdowns,
                        onCheckedChange = { wantSkip ->
                            if (wantSkip) showCountdownWarning = true else session.updateSkipCountdowns(false)
                        },
                    )
                }
            }

            SectionCard("Diagnostics") {
                OutlinedButton(onClick = { showTapsDialog = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("View Recent Taps (${session.log.recentTaps().size})")
                }
                Text(
                    "Skydroid v0.1.0 · Ported from Stardive (Apache-2.0) · Powered by Cactus Needle 3 (Apache-2.0).",
                    color = SkydroidColors.TextSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showCountdownWarning) {
        AlertDialog(
            onDismissRequest = { showCountdownWarning = false },
            title = { Text("Skip action countdowns?") },
            text = { Text("Skydroid can send messages, post, pay, or delete items immediately without a cancellation window. This stays active until turned off.") },
            confirmButton = {
                TextButton(onClick = {
                    session.updateSkipCountdowns(true)
                    showCountdownWarning = false
                }) { Text("Skip Countdowns", color = SkydroidColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showCountdownWarning = false }) { Text("Cancel") }
            },
        )
    }

    editingProvider?.let { provider ->
        KeyEditorDialog(
            provider = provider,
            session = session,
            onDismiss = { editingProvider = null },
        )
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
                    if (taps.isEmpty()) Text("No recent taps recorded.", color = SkydroidColors.TextSecondary)
                    else taps.forEach { Text(it, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTapsDialog = false }) { Text("Close") }
            },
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
        title = { Text("${provider.title} API Key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it; feedback = null },
                    label = { Text(if (hasSaved) "New key (replaces saved)" else "Paste API key") },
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
                feedback?.let { Text(it, fontSize = 12.sp, color = SkydroidColors.TextSecondary) }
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
        title = { Text("Custom OpenAI-Compatible API") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label") }, singleLine = true)
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL (e.g. https://.../v1)") }, singleLine = true)
                OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model ID") }, singleLine = true)
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API Key (optional for LAN)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Send screenshot", modifier = Modifier.weight(1f), fontSize = 13.sp)
                    Switch(checked = sendScreenshot, onCheckedChange = { sendScreenshot = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("0–1000 coordinates", modifier = Modifier.weight(1f), fontSize = 13.sp)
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
