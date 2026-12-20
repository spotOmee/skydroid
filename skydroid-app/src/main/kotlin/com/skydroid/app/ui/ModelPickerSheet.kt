package com.skydroid.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skydroid.actionmodels.ActionPreset
import com.skydroid.actionmodels.OpenRouterRouting
import com.skydroid.app.catalog.CatalogModel
import com.skydroid.app.session.ApiBackend
import com.skydroid.app.session.EngineMode
import com.skydroid.app.session.SessionController
import com.skydroid.app.session.SessionUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPickerSheet(
    session: SessionController,
    state: SessionUiState,
    onDismiss: () -> Unit,
) {
    val models by session.catalog.models.collectAsStateWithLifecycle()
    val favorites by session.catalog.favorites.collectAsStateWithLifecycle()
    val loading by session.catalog.loading.collectAsStateWithLifecycle()
    val routing by session.catalog.routing.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (models.isEmpty()) session.catalog.refresh()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SkydroidColors.Surface,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Select Action Model", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = SkydroidColors.TextPrimary, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Done") }
            }

            // Built-in Needle 3 option at the very top
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        session.switchEngineMode(EngineMode.NEEDLE3_OFFLINE)
                        onDismiss()
                    }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Needle 3 (Offline · Default)", fontWeight = FontWeight.Bold, color = SkydroidColors.Accent, fontSize = 15.sp)
                    Text("Built-in on-device tool-calling model · 0 KB sent online", fontSize = 12.sp, color = SkydroidColors.TextSecondary)
                }
                if (state.engineMode == EngineMode.NEEDLE3_OFFLINE) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SkydroidColors.Accent)
                }
            }

            HorizontalDivider()
            Spacer(Modifier.height(8.dp))

            // OpenRouter routing preference chips
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(OpenRouterRouting.RECOMMENDED, OpenRouterRouting.LATENCY, OpenRouterRouting.PRICE).forEach { rt ->
                    val selected = routing == rt
                    TextButton(onClick = { session.catalog.setRouting(rt) }) {
                        Text(
                            rt.title,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) SkydroidColors.Accent else SkydroidColors.TextSecondary,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search OpenRouter models…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
            Spacer(Modifier.height(8.dp))

            val presetModels = ActionPreset.entries.map { session.catalog.model(it.id) }
            val combined = (presetModels + models).distinctBy { it.id }
            val filtered = if (query.isBlank()) {
                combined.sortedByDescending { it.id in favorites }
            } else {
                combined.filter { it.matches(query) }
            }

            LazyColumn(modifier = Modifier.fillMaxWidth().height(340.dp)) {
                items(filtered, key = { it.id }) { m: CatalogModel ->
                    val pinned = m.id in favorites
                    val active = state.engineMode != EngineMode.NEEDLE3_OFFLINE &&
                        state.apiBackend == ApiBackend.OPEN_ROUTER_MODEL &&
                        state.openRouterModelId == m.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                session.updateApiBackend(ApiBackend.OPEN_ROUTER_MODEL, modelId = m.id)
                                if (state.engineMode == EngineMode.NEEDLE3_OFFLINE) {
                                    session.switchEngineMode(EngineMode.BYO_API)
                                }
                                onDismiss()
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(m.name, color = SkydroidColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("${m.provider} · ${m.inputPrice} in / ${m.outputPrice} out", color = SkydroidColors.TextSecondary, fontSize = 11.sp)
                        }
                        if (active) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SkydroidColors.Accent)
                        }
                        IconButton(onClick = { session.catalog.toggleFavorite(m.id) }) {
                            Icon(
                                Icons.Default.Star,
                                contentDescription = "Pin favorite",
                                tint = if (pinned) SkydroidColors.Warning else SkydroidColors.TextSecondary,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
