package com.shslabs.shstube.feature.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.vector.ImageVector
import com.shslabs.shstube.core.common.Platform
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.ui.isMobilePlatform
import com.shslabs.shstube.core.ui.readableWidth

private val morePlatforms = listOf(
    Platform.YOUTUBE, Platform.WHATSAPP, Platform.TIKTOK, Platform.INSTAGRAM, Platform.FACEBOOK, Platform.TWITTER,
    Platform.DAILYMOTION, Platform.VIMEO, Platform.BILIBILI, Platform.SOUNDCLOUD,
)

private class Shortcut(val title: String, val hint: String, val icon: ImageVector, val open: (HomeActions) -> Unit)

private val shortcuts = listOf(
    Shortcut("Downloaded files", "Open completed downloads", QtIcons.Download) { it.openLibrary() },
    Shortcut("Bulk download", "Many links at once", QtIcons.Checklist) { it.openBulk() },
    Shortcut("Subscriptions", "Channels you follow and their new videos", QtIcons.Subscriptions) { it.openSubscriptions() },
    Shortcut("Video playlists", if (isMobilePlatform) "Made on this phone" else "Made in SHS Tube", QtIcons.PlaylistPlay) { it.openPlaylists(false) },
    Shortcut("Music playlists", "Songs you saved", QtIcons.LibraryMusic) { it.openPlaylists(true) },
    Shortcut("Watch history", "Pick up where you left off", QtIcons.History) { it.openWatchHistory() },
    Shortcut("Browse sites", if (isMobilePlatform) "Videos are detected automatically" else "Open a site, copy a video's link, paste it here", QtIcons.Public) { it.openSites() },
)

@Composable
internal fun MoreTab(actions: HomeActions) {
    val space = MaterialTheme.spacing
    LazyColumn(
        Modifier.fillMaxSize().readableWidth(),
        contentPadding = PaddingValues(bottom = space.xxl + LocalBottomBarHeight.current),
    ) {
        item { HomeSectionHeader("Your tools") }
        items(shortcuts, key = { it.title }) { sc ->
            HomeDestinationRow(sc.title, sc.icon, { sc.open(actions) }, subtitle = sc.hint)
            MoreDivider()
        }
        if (isMobilePlatform) {
            item { HomeSectionHeader("Download from your favourite apps") }
            items(morePlatforms, key = { it.name }) { platform ->
                HomeDestinationRow(
                    platform.title, QtIcons.Help, { actions.openHowTo(platform.name) },
                    subtitle = "How to start", actionLabel = "How to download from ${platform.title}",
                )
                MoreDivider()
            }
        }
    }
}

@Composable
private fun MoreDivider() {
    HorizontalDivider(
        Modifier.padding(horizontal = MaterialTheme.spacing.lg),
        thickness = QtDepth.Border, color = MaterialTheme.colorScheme.outline,
    )
}
