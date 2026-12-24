package com.o2z.subidash.light.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.ui.theme.SubieColors
import com.o2z.subidash.light.ui.theme.SubieShapes
import com.o2z.subidash.light.ui.theme.SubieSpacing
import com.o2z.subidash.light.ui.theme.SubieTextStyles

/**
 * The buttons of the TestUI theme (the SubieScope reference). Every control clips before it paints,
 * so the pressed state never bleeds past the corner; all of them keep at least 44 dp of height for
 * the driver's glove.
 */

/** The primary CTA: solid [SubieColors.AccentBlueBright], white 15 sp SemiBold text, 52 dp tall. */
@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .height(SubieSpacing.PrimaryButtonHeight)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(SubieShapes.card())
            .background(SubieColors.AccentBlueBright)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = SubieSpacing.ScreenPaddingHorizontal),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = SubieTextStyles.ButtonLabel.copy(fontSize = 15.sp, color = SubieColors.White),
        )
    }
}

/** The secondary action: [SubieColors.SurfaceButtonSecondary] with a subtle 1 dp edge, 50 dp tall. */
@Composable
fun SecondaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .height(SubieSpacing.SecondaryButtonHeight)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(SubieShapes.card())
            .background(SubieColors.SurfaceButtonSecondary)
            .border(1.dp, SubieColors.BorderSubtle, SubieShapes.card())
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = SubieSpacing.ScreenPaddingHorizontal),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = SubieTextStyles.ButtonLabel, maxLines = 1)
    }
}

/**
 * The header pill with the red recording dot: an elevated chip with an 8 dp [SubieColors.AccentRed]
 * dot that turns hollow once [recording] stops, and the button label. Tapping it starts or stops a log.
 */
@Composable
fun RecordPill(
    text: String,
    modifier: Modifier = Modifier,
    recording: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .defaultMinSize(minHeight = 44.dp)
            .clip(SubieShapes.pill())
            .background(SubieColors.SurfaceCardElevated)
            .border(1.dp, SubieColors.BorderSubtle, SubieShapes.pill())
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(8.dp).clip(CircleShape).background(if (recording) SubieColors.AccentRed else SubieColors.AccentBlueTrack),
        )
        Spacer(Modifier.width(8.dp))
        Text(text, style = SubieTextStyles.ButtonLabel, maxLines = 1)
    }
}

@Preview(name = "Buttons", showBackground = true, backgroundColor = 0xFF080B10, widthDp = 300, heightDp = 220)
@Composable
private fun PreviewSubieButtons() {
    androidx.compose.foundation.layout.Column(
        Modifier.padding(SubieSpacing.ScreenPaddingHorizontal),
        Arrangement.spacedBy(SubieSpacing.GridGap),
    ) {
        PrimaryButton("Record") {}
        SecondaryButton("Replay log") {}
        SecondaryButton("Retry this pull", enabled = false) {}
        RecordPill("Record", recording = true) {}
    }
}
