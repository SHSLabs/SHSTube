package com.shslabs.shstube.feature.home

import androidx.compose.runtime.Composable

/** The picker returns bounded metadata bytes, never a platform URI to shared UI. */
@Composable
internal expect fun rememberTorrentFilePicker(onPicked: (ByteArray?) -> Unit): () -> Unit
