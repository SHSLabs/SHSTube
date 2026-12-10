package com.shslabs.shstube.feature.library

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.shslabs.shstube.core.common.sourcePlatformLabel
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.DownloadTask

@Composable
internal fun DownloadSourceBadge(task: DownloadTask, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        tonalElevation = QtDepth.Elevation,
        shadowElevation = QtDepth.Elevation,
    ) {
        Text(
            "Source: ${task.sourcePlatformLabel()}",
            modifier = Modifier.padding(horizontal = MaterialTheme.spacing.sm, vertical = MaterialTheme.spacing.xs),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}
