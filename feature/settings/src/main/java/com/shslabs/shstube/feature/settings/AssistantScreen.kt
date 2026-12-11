package com.shslabs.shstube.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shslabs.shstube.core.data.AssistantIdentity
import com.shslabs.shstube.core.data.AssistantRole
import com.shslabs.shstube.core.data.AssistantSession
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.spacing
import com.shslabs.shstube.core.ui.readableWidth
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun AssistantScreen(onBack: () -> Unit) {
    val vm = koinViewModel<AssistantViewModel>()
    val chat by vm.chat.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val spacing = MaterialTheme.spacing
    val list = rememberLazyListState()
    val lastItem = chat.messages.size + if (chat.isSending || chat.failure != null) 1 else 0
    LaunchedEffect(lastItem, chat.isSending, chat.failure, list.layoutInfo.viewportSize.height) {
        list.scrollToItem(lastItem)
    }
    Scaffold(topBar = { SettingsTopBar("Assistant", onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().readableWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = spacing.sm),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = vm::clear,
                    enabled = !chat.isSending && chat.messages.size > 1,
                    shape = MaterialTheme.shapes.medium,
                ) { Text("New chat") }
            }
            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(spacing.lg),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                item("privacy") {
                    Text(
                        "Messages are sent to the external chat service only when you send or retry. " +
                            "History stays in memory until you start a new chat or the app process closes. " +
                            "No account or cloud sync. Do not send passwords or private files.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                itemsIndexed(chat.messages, key = { index, _ -> "message-$index" }) { _, message ->
                    val user = message.role == AssistantRole.USER
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = if (user) Alignment.End else Alignment.Start,
                    ) {
                        AssistantCard(Modifier.fillMaxWidth(0.94f), user = user) {
                            Text(
                                if (user) "You" else AssistantIdentity.NAME,
                                style = MaterialTheme.typography.labelLarge,
                            )
                            SelectionContainer {
                                Text(message.content, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                if (chat.isSending) item("typing") {
                    Text(
                        "${AssistantIdentity.NAME} is typing…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                        },
                    )
                }
                chat.failure?.let { failure ->
                    item("error") {
                        AssistantCard(Modifier.fillMaxWidth()) {
                            Text(
                                failure.description,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                            // Stacked actions keep labels readable at larger font scales and narrow widths.
                            TextButton(onClick = vm::retry, shape = MaterialTheme.shapes.medium) {
                                Text("Retry reply")
                            }
                            TextButton(onClick = vm::discardFailedMessage, shape = MaterialTheme.shapes.medium) {
                                Text("Remove failed message")
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = QtDepth.Border, color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth().padding(spacing.lg),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = vm::editDraft,
                    label = { Text("Message") },
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.medium,
                    maxLines = 4,
                    supportingText = { Text("${draft.length}/${AssistantSession.MAX_MESSAGE_LENGTH}") },
                )
                Button(
                    onClick = vm::send,
                    enabled = draft.isNotBlank() && !chat.isSending && chat.failure == null,
                    modifier = Modifier.sizeIn(minHeight = spacing.xxxxxl),
                    shape = MaterialTheme.shapes.medium,
                ) { Text("Send") }
            }
        }
    }
}

@Composable
private fun AssistantCard(
    modifier: Modifier = Modifier,
    user: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    OutlinedCard(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(QtDepth.Border, colors.outline),
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (user) colors.primaryContainer else colors.surfaceContainerLow,
            contentColor = if (user) colors.onPrimaryContainer else colors.onSurface,
        ),
        elevation = CardDefaults.outlinedCardElevation(
            defaultElevation = QtDepth.Elevation,
            pressedElevation = QtDepth.Elevation,
            focusedElevation = QtDepth.Elevation,
            hoveredElevation = QtDepth.Elevation,
            draggedElevation = QtDepth.Elevation,
            disabledElevation = QtDepth.Elevation,
        ),
    ) {
        Column(
            Modifier.padding(MaterialTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm),
            content = content,
        )
    }
}
