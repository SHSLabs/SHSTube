package com.shslabs.shstube.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import com.shslabs.shstube.core.common.Format
import com.shslabs.shstube.core.common.Urls
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.model.MediaItem
import com.shslabs.shstube.core.ui.LocalWatchProgress

/** Home-local components leave the shared components used by other screens unchanged. */
@Composable
internal fun HomeIconAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.size(MaterialTheme.spacing.xxxxxl).clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(MaterialTheme.spacing.xxl))
    }
}

@Composable
internal fun HomeFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val space = MaterialTheme.spacing
    Row(
        Modifier.sizeIn(minWidth = space.xxxxxl, minHeight = space.xxxxxl).clip(MaterialTheme.shapes.medium)
            .background(if (selected) cs.surfaceContainerHigh else cs.surface)
            .border(QtDepth.Border, if (selected) cs.onSurface else cs.outline, MaterialTheme.shapes.medium)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = space.md, vertical = space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(space.sm),
    ) {
        if (selected) Icon(QtIcons.Check, null, tint = cs.onSurface, modifier = Modifier.size(space.lg))
        Text(label, style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
    }
}

@Composable
internal fun HomeThumbnail(url: String?, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large),
        contentAlignment = Alignment.Center,
    ) {
        if (url == null) Icon(QtIcons.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        else AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
internal fun HomeDestinationRow(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionLabel: String = "Open $title",
) {
    val space = MaterialTheme.spacing
    Row(
        modifier.fillMaxWidth().sizeIn(minWidth = space.xxxxxl, minHeight = space.xxxxxl)
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = actionLabel, onClick = onClick)
            .padding(horizontal = space.lg, vertical = space.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(space.md),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(space.xxl))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(space.xs)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(QtIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(space.xl))
    }
}

@Composable
internal fun HomeSectionHeader(title: String, onMore: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    val space = MaterialTheme.spacing
    Row(
        modifier.fillMaxWidth().padding(start = space.lg, end = space.lg, top = space.xxl, bottom = space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(space.sm),
    ) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (onMore != null) Row(
            Modifier.heightIn(min = space.xxxxxl).clip(MaterialTheme.shapes.medium)
                .clickable(role = Role.Button, onClickLabel = "See all $title", onClick = onMore)
                .semantics { contentDescription = "See all $title" }.padding(horizontal = space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("See all", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            Icon(QtIcons.ChevronRight, null, modifier = Modifier.size(space.xl))
        }
    }
}

@Composable
internal fun HomeFooterLoading() {
    Box(Modifier.fillMaxWidth().padding(MaterialTheme.spacing.xl), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            strokeWidth = QtDepth.Border,
            modifier = Modifier.size(MaterialTheme.spacing.xxl).semantics { contentDescription = "Loading more" },
        )
    }
}

@Composable
internal fun HomeLoadingState(modifier: Modifier = Modifier) {
    HomeMessageState("Loading", "", modifier)
}

@Composable
internal fun HomeMessageState(title: String, message: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    val space = MaterialTheme.spacing
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(space.xxl),
            verticalArrangement = Arrangement.spacedBy(space.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onRetry != null) Row(
                Modifier.heightIn(min = space.xxxxxl).clip(MaterialTheme.shapes.medium)
                    .border(QtDepth.Border, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                    .clickable(role = Role.Button, onClickLabel = "Try again", onClick = onRetry)
                    .padding(horizontal = space.lg, vertical = space.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(space.sm),
            ) {
                Icon(QtIcons.Refresh, null, modifier = Modifier.size(space.xl))
                Text("Try again", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Flat media content: captions stay below the image instead of over a gradient. */
@Composable
internal fun HomeMediaCard(
    item: MediaItem,
    onOpen: () -> Unit,
    onDownload: (() -> Unit)? = null,
    onChannel: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val space = MaterialTheme.spacing
    val cs = MaterialTheme.colorScheme
    val watched = Urls.youtubeVideoId(item.url)?.let { LocalWatchProgress.current[it] }
    Column(
        modifier.sizeIn(minWidth = space.xxxxxl, minHeight = space.xxxxxl).clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClickLabel = "Open ${item.title}", onClick = onOpen),
    ) {
        HomeThumbnail(item.thumbnail, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        if (watched != null && watched >= 0.02f) Box(
            Modifier.fillMaxWidth().height(space.xs).background(cs.surfaceContainerHighest)
                .semantics {
                    contentDescription = "Watch progress"
                    progressBarRangeInfo = ProgressBarRangeInfo(watched.coerceIn(0f, 1f), 0f..1f)
                },
        ) {
            Box(Modifier.fillMaxWidth(watched.coerceIn(0f, 1f)).height(space.xs).background(cs.onSurfaceVariant))
        }
        Row(Modifier.fillMaxWidth().padding(top = space.sm), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(end = space.sm)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, color = cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.uploader.isNotBlank()) Text(
                    item.uploader,
                    modifier = if (onChannel == null) Modifier.padding(top = space.xs) else Modifier
                        .sizeIn(minWidth = space.xxxxxl, minHeight = space.xxxxxl).clip(MaterialTheme.shapes.small)
                        .clickable(role = Role.Button, onClickLabel = "Open channel ${item.uploader}", onClick = onChannel)
                        .padding(vertical = space.md),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val metadata = listOfNotNull(
                    if (item.isLive) "LIVE" else Format.duration(item.durationSec).takeIf { item.durationSec > 0 },
                    Format.views(item.viewCount, item.isLive).takeIf { it.isNotBlank() },
                    item.uploadDate?.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (metadata.isNotEmpty()) Text(
                    metadata, style = MonoTextStyle, color = cs.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = space.xs),
                )
            }
            if (onDownload != null) HomeIconAction(QtIcons.Download, "Download ${item.title}", onDownload)
        }
    }
}
