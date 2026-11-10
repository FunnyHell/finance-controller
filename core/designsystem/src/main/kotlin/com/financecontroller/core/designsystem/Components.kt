package com.financecontroller.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Large squircle container: tone-on-tone elevation and a hairline border, no drop shadow. */
@Composable
fun OneUiCard(
    modifier: Modifier = Modifier,
    color: Color = OneUi.Surface,
    borderColor: Color = OneUi.Outline,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = OneUi.CardShape
    Surface(
        modifier = modifier
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = color,
        contentColor = OneUi.OnSurface,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

/**
 * One UI ergonomic split for compact screens: the upper part only shows information,
 * everything that needs a thumb lives in the lower part.
 */
@Composable
fun OneUiSplitScaffold(
    modifier: Modifier = Modifier,
    viewingFraction: Float = 0.38f,
    viewing: @Composable BoxScope.() -> Unit,
    interaction: @Composable BoxScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier.fillMaxWidth().weight(viewingFraction).padding(horizontal = 24.dp),
            contentAlignment = Alignment.BottomStart,
            content = viewing,
        )
        Box(modifier = Modifier.fillMaxWidth().weight(1f - viewingFraction), content = interaction)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = OneUi.OnSurfaceDim,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
    enabled: Boolean = true,
    minHeight: Dp = 48.dp,
) {
    val haptics = rememberHaptics()
    val background = when {
        !enabled -> OneUi.SurfaceHigh
        filled -> color
        else -> OneUi.SurfaceHigh
    }
    val content = when {
        !enabled -> OneUi.OnSurfaceDim
        filled -> Color.White
        else -> color
    }
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .clip(OneUi.ChipShape)
            .background(background)
            .clickable(enabled = enabled) {
                haptics.click()
                onClick()
            }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = content, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SelectableChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectedColor: Color = MaterialTheme.colorScheme.primary,
    leadingDot: Color? = null,
) {
    val haptics = rememberHaptics()
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(OneUi.ChipShape)
            .background(if (selected) selectedColor.copy(alpha = 0.22f) else OneUi.SurfaceHigh)
            .border(1.dp, if (selected) selectedColor else OneUi.Outline, OneUi.ChipShape)
            .clickable {
                haptics.click()
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leadingDot != null) {
            Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(leadingDot))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) OneUi.OnSurface else OneUi.OnSurfaceDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    accent: Color = MaterialTheme.colorScheme.primary,
) {
    val haptics = rememberHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(OneUi.ChipShape)
            .background(if (checked) accent.copy(alpha = 0.16f) else OneUi.SurfaceHigh)
            .border(1.dp, if (checked) accent else OneUi.Outline, OneUi.ChipShape)
            .clickable {
                haptics.click()
                onCheckedChange(!checked)
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = OneUi.OnSurface)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
        }
        Switch(
            checked = checked,
            onCheckedChange = {
                haptics.click()
                onCheckedChange(it)
            },
            colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Color.White),
        )
    }
}

@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.labelMedium,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(OneUi.ChipShape)
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = OneUi.OnSurfaceDim,
        modifier = modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 8.dp),
    )
}

@Composable
fun VSpace(height: Dp) {
    Spacer(Modifier.height(height))
}
