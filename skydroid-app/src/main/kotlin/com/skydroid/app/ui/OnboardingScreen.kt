package com.skydroid.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

@Composable
private fun ModeChoiceCard(
    title: String,
    badge: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalSkydroidPalette.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    Surface(
        shape = shape,
        color = p.surface,
        shadowElevation = if (p.isDark) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interaction, pressedScale = 0.97f)
            .clip(shape)
            .border(
                width = if (highlighted) 1.5.dp else 0.75.dp,
                color = if (highlighted) p.accent else p.separator,
                shape = shape,
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                color = p.textPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.3).sp,
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (highlighted) p.accentSoft else p.surfaceRaised,
            ) {
                Text(
                    text = badge,
                    color = if (highlighted) p.accentText else p.textPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}
