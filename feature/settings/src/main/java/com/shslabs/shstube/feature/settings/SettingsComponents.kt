package com.shslabs.shstube.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing

@Composable
internal fun SettingsTopBar(title: String, onBack: () -> Unit) {
    val spacing = MaterialTheme.spacing
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(spacing.xxxxxl)) {
            Icon(QtIcons.ArrowBack, "Back", modifier = Modifier.size(spacing.xxl))
        }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
    }
}

@Composable
internal fun SettingsGroup(content: @Composable () -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.spacing.lg),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        elevation = CardDefaults.outlinedCardElevation(
            defaultElevation = QtDepth.Elevation,
            pressedElevation = QtDepth.Elevation,
            focusedElevation = QtDepth.Elevation,
            hoveredElevation = QtDepth.Elevation,
            draggedElevation = QtDepth.Elevation,
            disabledElevation = QtDepth.Elevation,
        ),
        border = BorderStroke(QtDepth.Border, MaterialTheme.colorScheme.outline),
    ) { content() }
}

@Composable
fun GroupLabel(text: String) {
    val spacing = MaterialTheme.spacing
    Text(
        text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = spacing.lg, end = spacing.lg, top = spacing.xxl, bottom = spacing.sm)
            .semantics { heading() },
    )
}

@Composable
fun RowDivider() = HorizontalDivider(thickness = QtDepth.Border, color = MaterialTheme.colorScheme.outlineVariant)

/** Settings row with an icon, wrapping text and one navigation action. */
@Composable
fun NavRow(
    icon: ImageVector?,
    title: String,
    summary: String? = null,
    trailing: String? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    val spacing = MaterialTheme.spacing
    Row(
        Modifier.fillMaxWidth().sizeIn(minWidth = spacing.xxxxxl, minHeight = spacing.xxxxxl)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = MaterialTheme.colorScheme.primary),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.size(spacing.xxl))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (trailing != null) Text(trailing, style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(QtIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(spacing.xxl))
    }
}

@Composable
fun SwitchRow(title: String, summary: String?, checked: Boolean, icon: ImageVector? = null, onChange: (Boolean) -> Unit) {
    val spacing = MaterialTheme.spacing
    Row(
        Modifier.fillMaxWidth().sizeIn(minWidth = spacing.xxxxxl, minHeight = spacing.xxxxxl)
            .toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = MaterialTheme.colorScheme.primary),
                role = Role.Switch,
                onValueChange = onChange,
            )
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(spacing.xxl))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
fun RadioRow(title: String, selected: Boolean, onClick: () -> Unit) {
    val spacing = MaterialTheme.spacing
    Row(
        Modifier.fillMaxWidth().sizeIn(minWidth = spacing.xxxxxl, minHeight = spacing.xxxxxl)
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = MaterialTheme.colorScheme.primary),
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = spacing.lg, vertical = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        RadioButton(selected = selected, onClick = null)
    }
}
