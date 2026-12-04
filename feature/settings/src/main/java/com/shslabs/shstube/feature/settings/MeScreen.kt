package com.shslabs.shstube.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.shslabs.shstube.core.designsystem.LocalBottomBarHeight
import com.shslabs.shstube.core.designsystem.MonoTextStyle
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.icon.QtIcons
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.ui.readableWidth
import kotlinx.coroutines.launch

private data class ContactLink(val label: String, val value: String, val uri: String)

private val contactLinks = listOf(
    ContactLink("Email", "shslab.org@gmail.com", "mailto:shslab.org@gmail.com"),
    ContactLink("YouTube", "https://youtube.com/shslabs", "https://youtube.com/shslabs"),
    ContactLink("Facebook", "https://facebook.com/shslabs", "https://facebook.com/shslabs"),
    ContactLink("X", "https://x.com/shslabs_org", "https://x.com/shslabs_org"),
    ContactLink("Instagram", "https://instagram.com/shs_shobuj", "https://instagram.com/shs_shobuj"),
    ContactLink("GitHub", "https://github.com/shslabs", "https://github.com/shslabs"),
)

private data class PaymentDetails(val label: String, val value: String)

private val paymentDetails = listOf(
    PaymentDetails("USDT (TRC20)", "TH75J4zaMPwhyR3QxEFdwTCgU2Pp3yPUEr"),
    PaymentDetails("WebMoney WMT", "T202226490170"),
    PaymentDetails("WebMoney WMZ", "Z430378899900"),
    PaymentDetails("bKash (Local)", "01310211442"),
)

@Composable
fun MeScreen() {
    val context = LocalContext.current
    val spacing = MaterialTheme.spacing
    val bottomBarHeight = LocalBottomBarHeight.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun confirm(message: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message)
        }
    }

    fun openLink(uri: String) {
        val intent = Intent(
            if (uri.startsWith("mailto:")) Intent.ACTION_SENDTO else Intent.ACTION_VIEW,
            Uri.parse(uri),
        )
        if (runCatching { context.startActivity(intent) }.isFailure) {
            confirm("No app can open this link.")
        }
    }

    fun copy(details: PaymentDetails) {
        val copied = runCatching {
            val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
            clipboard.setPrimaryClip(ClipData.newPlainText(details.label, details.value))
        }.isSuccess
        confirm(if (copied) "${details.label} copied" else "Couldn't copy ${details.label}")
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        snackbarHost = {
            SnackbarHost(snackbar, Modifier.padding(bottom = bottomBarHeight + spacing.sm)) { data ->
                Surface(
                    modifier = Modifier.padding(horizontal = spacing.lg).semantics { liveRegion = LiveRegionMode.Polite },
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    tonalElevation = QtDepth.Elevation,
                    shadowElevation = QtDepth.Elevation,
                ) {
                    Text(data.visuals.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(spacing.lg))
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).readableWidth(),
            contentPadding = PaddingValues(
                start = spacing.lg,
                end = spacing.lg,
                top = spacing.lg,
                bottom = bottomBarHeight + spacing.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            item {
                Text("Me", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            }
            item {
                MeCard {
                    Column(
                        Modifier.fillMaxWidth().padding(spacing.xxl),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        Image(
                            painterResource(R.drawable.jd_avatar),
                            contentDescription = "Photo of Sazzad Hussain Shobuj",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(spacing.xxxxxl).clip(MaterialTheme.shapes.large),
                        )
                        Text(
                            "Sazzad Hussain Shobuj",
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                        )
                        Text("Developer · SHSLabs", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    MeDivider()
                    MeActionRow("Company", "@Shslab-inc", QtIcons.OpenInNew, "Open company on GitHub") {
                        openLink("https://github.com/Shslab-inc")
                    }
                    MeDivider()
                    MeActionRow("Blog", "https://shslab.cyou", QtIcons.OpenInNew, "Open blog") {
                        openLink("https://shslab.cyou")
                    }
                    MeDivider()
                    MeActionRow("GitHub", "shslabs/SHSTube", QtIcons.OpenInNew, "Open GitHub repository") {
                        openLink("https://github.com/shslabs/SHSTube")
                    }
                }
            }
            item { MeSectionHeading("Contact") }
            item {
                MeCard {
                    contactLinks.forEachIndexed { index, link ->
                        if (index > 0) MeDivider()
                        MeActionRow(link.label, link.value, QtIcons.OpenInNew, "Open ${link.label}") {
                            openLink(link.uri)
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    MeSectionHeading("Support and payments")
                    Text(
                        "Tap a row to copy its details.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                MeCard {
                    paymentDetails.forEachIndexed { index, details ->
                        if (index > 0) MeDivider()
                        MeActionRow(details.label, details.value, QtIcons.ContentCopy, "Copy ${details.label}") {
                            copy(details)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MeSectionHeading(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

@Composable
private fun MeCard(content: @Composable () -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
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
private fun MeDivider() {
    HorizontalDivider(thickness = QtDepth.Border, color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun MeActionRow(
    label: String,
    value: String,
    actionIcon: ImageVector,
    actionLabel: String,
    onClick: () -> Unit,
) {
    val spacing = MaterialTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth()
            .sizeIn(minWidth = spacing.xxxxxl, minHeight = spacing.xxxxxl)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = MaterialTheme.colorScheme.primary),
                role = Role.Button,
                onClickLabel = actionLabel,
                onClick = onClick,
            )
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MonoTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(actionIcon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(spacing.xxl))
    }
}
