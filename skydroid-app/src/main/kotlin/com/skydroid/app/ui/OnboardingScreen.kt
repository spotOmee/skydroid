package com.skydroid.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skydroid.app.session.EngineMode

/**
 * Clean first-launch mode picker: Default (`Needle 3` offline) vs Custom API (`Your API`).
 */
@Composable
fun OnboardingScreen(
    onSelectMode: (EngineMode) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SkydroidColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Skydroid",
            color = SkydroidColors.TextPrimary,
            fontSize = 40.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(44.dp))

        ModeChoiceCard(
            title = "Needle 3",
            badge = "Default · Offline",
            highlighted = true,
            onClick = { onSelectMode(EngineMode.NEEDLE3_OFFLINE) },
        )
        Spacer(Modifier.height(14.dp))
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
    val shape = RoundedCornerShape(20.dp)
    Surface(
        shape = shape,
        color = SkydroidColors.Surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(
                width = if (highlighted) 1.5.dp else 1.dp,
                color = if (highlighted) SkydroidColors.Accent else SkydroidColors.SurfaceRaised,
                shape = shape,
            )
            .clickable { onClick() },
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
                color = SkydroidColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (highlighted) SkydroidColors.AccentSoft else SkydroidColors.SurfaceRaised,
            ) {
                Text(
                    text = badge,
                    color = if (highlighted) SkydroidColors.Accent else SkydroidColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}
