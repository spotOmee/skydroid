package com.skydroid.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydroid.app.session.EngineMode

@Composable
fun OnboardingScreen(
    onSelectMode: (EngineMode) -> Unit,
) {
    val p = LocalSkydroidPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SkydroidBrandMark()
        Spacer(Modifier.height(18.dp))
        Text(
            text = "Skydroid",
            style = MaterialTheme.typography.displaySmall,
            color = p.textPrimary,
        )
        Spacer(Modifier.height(48.dp))

        ModeChoiceCard(
            title = "Needle 3",
            badge = "Default · Offline",
            highlighted = true,
            onClick = { onSelectMode(EngineMode.NEEDLE3_OFFLINE) },
        )
        Spacer(Modifier.height(12.dp))
        ModeChoiceCard(
            title = "Custom API",
            badge = "Bring Your Own AI",
            highlighted = false,
            onClick = { onSelectMode(EngineMode.BYO_API) },
        )
    }
}

/** Crisp vector waveform emblem matching the adaptive launcher icon. */
@Composable
private fun SkydroidBrandMark() {
    val p = LocalSkydroidPalette.current
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = p.surface,
        shadowElevation = if (p.isDark) 0.dp else 2.dp,
        modifier = Modifier
            .size(72.dp)
            .border(0.75.dp, p.separator, RoundedCornerShape(22.dp)),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(18.dp)
                    .clip(CircleShape)
                    .background(p.textPrimary),
            )
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(p.accent),
            )
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(22.dp)
                    .clip(CircleShape)
                    .background(p.textPrimary),
            )
        }
    }
}

@Composable
private fun ModeChoiceCard(
    title: String,
    badge: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalSkydroidPalette.current
    val interaction = remember { MutableInteractionSource() }
    Surface(
        shape = SkydroidShapes.card,
        color = p.surface,
        shadowElevation = if (p.isDark) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interaction, pressedScale = 0.97f)
            .clip(SkydroidShapes.card)
            .border(
                width = if (highlighted) 1.5.dp else 0.75.dp,
                color = if (highlighted) p.accent else p.separator,
                shape = SkydroidShapes.card,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    color = p.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.3).sp,
                )
                Surface(
                    shape = SkydroidShapes.chip,
                    color = if (highlighted) p.accentSoft else p.surfaceRaised,
                ) {
                    Text(
                        text = badge,
                        color = if (highlighted) p.accentText else p.textPrimary,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = if (highlighted) p.accentText else p.textSecondary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
