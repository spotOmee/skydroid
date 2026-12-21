package com.skydroid.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    val p = LocalSkydroidPalette.current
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
        containerColor = p.surface,
        scrimColor = p.scrim,
        shape = SkydroidShapes.sheet,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 6.dp)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(p.handleBar),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Models",
                    style = MaterialTheme.typography.titleLarge,
                    color = p.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Done", color = p.accentText, fontWeight = FontWeight.SemiBold)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(SkydroidShapes.field)
                    .clickable {
                        session.switchEngineMode(EngineMode.NEEDLE3_OFFLINE)
                        onDismiss()
                    }
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Needle 3",
                    fontWeight = FontWeight.SemiBold,
                    color = p.textPrimary,
                    fontSize = 15.sp,
                )
                StatusChip(
                    text = "Offline",
                    active = state.engineMode == EngineMode.NEEDLE3_OFFLINE,
                )
                Spacer(Modifier.weight(1f))
                if (state.engineMode == EngineMode.NEEDLE3_OFFLINE) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Active",
                        tint = p.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            HairlineDivider()
            Spacer(Modifier.height(8.dp))

            val routes = listOf(OpenRouterRouting.RECOMMENDED, OpenRouterRouting.LATENCY, OpenRouterRouting.PRICE)
            AppleSegmentedControl(
                labels = routes.map { it.title },
                selectedIndex = routes.indexOf(routing).coerceAtLeast(0),
                accentActiveText = false,
                onSelect = { idx -> session.catalog.setRouting(routes[idx]) },
            )
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search models", color = p.textSecondary) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = p.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                                tint = p.textSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                shape = SkydroidShapes.field,
                colors = skydroidTextFieldColors(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (loading) {
                LinearProgressIndicator(
                    color = p.accent,
                    trackColor = p.surfaceRaised,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
            Spacer(Modifier.height(8.dp))

            val presetModels = remember(models) { ActionPreset.entries.map { session.catalog.model(it.id) } }
            val combined = remember(presetModels, models) { (presetModels + models).distinctBy { it.id } }
            val filtered = remember(combined, query, favorites) {
                if (query.isBlank()) {
                    combined.sortedByDescending { it.id in favorites }
                } else {
                    combined.filter { it.matches(query) }
                }
            }

            if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "No models match \"$query\"",
                        color = p.textSecondary,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = { query = "" }) {
                        Text("Clear search", color = p.accentText, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().height(340.dp)) {
                    items(filtered, key = { it.id }) { m: CatalogModel ->
                        val pinned = m.id in favorites
                        val active = state.engineMode != EngineMode.NEEDLE3_OFFLINE &&
                            state.apiBackend == ApiBackend.OPEN_ROUTER_MODEL &&
                            state.openRouterModelId == m.id
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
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
                                    Text(
                                        text = m.name,
                                        color = p.textPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${m.inputPrice} / ${m.outputPrice}",
                                        color = p.textSecondary,
                                        fontSize = 11.sp,
                                    )
                                }
                                if (active) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Active",
                                        tint = p.accent,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                }
                                IconButton(
                                    onClick = { session.catalog.toggleFavorite(m.id) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Star,
                                        contentDescription = if (pinned) "Unpin ${m.name}" else "Pin ${m.name}",
                                        tint = if (pinned) p.accent else p.separator,
                                    )
                                }
                            }
                            HairlineDivider()
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
