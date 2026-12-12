package com.shslabs.shstube.core.media

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.shslabs.shstube.core.data.music.*
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient

/** Each open owns one fresh logical resolution and one response/permit, including seek and retry. */
@UnstableApi
internal class MusicStreamResolver(
    repository: MusicRepository,
    scheduler: ProviderRequestScheduler,
    transport: MusicMediaHttp,
    private val localFiles: MusicLocalFiles,
    private val localFactory: DataSource.Factory,
) : DataSource {
    private var local: DataSource? = null
    private val clients = mutableMapOf<com.shslabs.shstube.core.model.MusicSource, OkHttpClient>()
    private val session = MusicStreamSession(
        resolve = { resolveMusicPlaybackStream(repository, it) },
        acquire = scheduler::acquireMedia,
        calls = { source -> clients.getOrPut(source) { transport.client(OkHttpClient(), source) } },
    )
    private val listeners = mutableListOf<TransferListener>()
    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        local?.addTransferListener(transferListener)
    }
    override fun open(dataSpec: DataSpec): Long {
        close()
        val key = MusicPlayback.key(dataSpec.uri) ?: throw IOException("Invalid music identity")
        try {
            when (val file = runBlocking { localFiles.lookup(key) }) {
                is MusicLocalFile.Available -> {
                    val source = localFactory.createDataSource().also { local = it }
                    listeners.forEach(source::addTransferListener)
                    return source.open(dataSpec.withUri(Uri.parse(file.uri)))
                }
                MusicLocalFile.Missing -> throw IOException("The downloaded file is missing. Remove its download entry before choosing a network stream.")
                MusicLocalFile.None -> Unit
            }
            return session.open(key, dataSpec.position, dataSpec.length)
        } catch (error: Throwable) { close(); throw error }
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        local?.read(buffer, offset, length) ?: session.read(buffer, offset, length)
    override fun getUri(): Uri? = local?.uri ?: session.uri?.let(Uri::parse)
    override fun getResponseHeaders(): Map<String, List<String>> = local?.responseHeaders ?: session.headers
    override fun close() {
        val source = local
        local = null
        try { source?.close() } finally { session.close() }
    }
}

/** Provider routes bypass the legacy extractor resolver; all other sources retain their factory. */
@UnstableApi
internal class MusicDataSourceFactory(
    private val legacy: DataSource.Factory,
    private val music: () -> DataSource,
) : DataSource.Factory {
    override fun createDataSource(): DataSource = object : DataSource {
        private var source: DataSource? = null
        private val listeners = mutableListOf<TransferListener>()
        override fun addTransferListener(transferListener: TransferListener) { listeners += transferListener; source?.addTransferListener(transferListener) }
        override fun open(dataSpec: DataSpec): Long {
            close()
            val selected = if (dataSpec.uri.scheme == "shsmusic") music() else legacy.createDataSource()
            source = selected
            return try {
                listeners.forEach(selected::addTransferListener)
                selected.open(dataSpec)
            } catch (error: Throwable) { close(); throw error }
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int) = checkNotNull(source).read(buffer, offset, length)
        override fun getUri() = source?.uri
        override fun getResponseHeaders() = source?.responseHeaders.orEmpty()
        override fun close() { val previous = source; source = null; previous?.close() }
    }
}
