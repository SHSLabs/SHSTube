package com.shslabs.shstube.core.download

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Transport fixtures only: no temporary CDN URLs or external network dependency. */
class ParallelHttpDownloaderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val bytes = ByteArray(2 * 1024 * 1024 + 17) { (it % 251).toByte() }

    @Test
    fun rangesMergeExactlyAndCompletedPartsResumeWithoutFetchingPayloads() = runBlocking {
        val payloads = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val range = request.header("Range")!!.removePrefix("bytes=").split('-').map(String::toInt)
            if (range[1] > 0) payloads.incrementAndGet()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
                .header("ETag", "\"stable\"")
                .header("Content-Range", "bytes ${range[0]}-${range[1]}/${bytes.size}")
                .body(bytes.copyOfRange(range[0], range[1] + 1).toResponseBody()).build()
        }.build()
        val transport = ParallelHttpDownloader(client, Semaphore(4), Mutex(), connectionLimit = { 4 })
        val part = tmp.newFile("range.part")
        val counter = AtomicLong()
        var activity = emptyList<DownloadChunk>()
        transport.fetch("https://download.example/file", emptyMap(), part, 4, counter, AtomicLong(), SpeedMeter()) { activity = it }
        assertArrayEquals(bytes, part.readBytes())
        assertEquals(bytes.size.toLong(), counter.get())
        assertTrue(activity.all { it.downloadedBytes == it.totalBytes && !it.active })
        val before = payloads.get()
        transport.fetch("https://download.example/file", emptyMap(), part, 1, counter, AtomicLong(), SpeedMeter())
        assertEquals(before, payloads.get())
        assertArrayEquals(bytes, part.readBytes())
    }

    @Test
    fun serverRejectingRangesAfterProbeRestartsAsOneStream() = runBlocking {
        val single = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val probe = request.header("Range") == "bytes=0-0"
            if (request.header("Range") == null) single.incrementAndGet()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (probe) 206 else 200).message("OK")
                .apply { if (probe) header("Content-Range", "bytes 0-0/${bytes.size}") }
                .body((if (probe) bytes.copyOf(1) else bytes).toResponseBody()).build()
        }.build()
        val transport = ParallelHttpDownloader(client, Semaphore(4), Mutex(), connectionLimit = { 4 })
        val part = tmp.newFile("fallback.part")
        transport.fetch("https://download.example/file", emptyMap(), part, 4, AtomicLong(), AtomicLong(), SpeedMeter())
        assertEquals(1, single.get())
        assertArrayEquals(bytes, part.readBytes())
    }

    @Test
    fun identicalEtagsOnDifferentResourcesDoNotReuseParts() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val range = request.header("Range")!!.removePrefix("bytes=").split('-').map(String::toInt)
            val body = bytes.copyOfRange(range[0], range[1] + 1)
            if (request.url.encodedPath == "/second") body.indices.forEach { body[it] = (body[it].toInt() xor 127).toByte() }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
                .header("ETag", "\"same-etag\"")
                .header("Content-Range", "bytes ${range[0]}-${range[1]}/${bytes.size}")
                .body(body.toResponseBody()).build()
        }.build()
        val transport = ParallelHttpDownloader(client, Semaphore(4), Mutex(), connectionLimit = { 4 })
        val part = tmp.newFile("identity.part")
        transport.fetch("https://download.example/first", emptyMap(), part, 4, AtomicLong(), AtomicLong(), SpeedMeter())
        transport.fetch("https://download.example/second", emptyMap(), part, 4, AtomicLong(), AtomicLong(), SpeedMeter())
        assertArrayEquals(ByteArray(bytes.size) { (bytes[it].toInt() xor 127).toByte() }, part.readBytes())
    }

    @Test
    fun unvalidatedSingleStreamPrefixIsNeverImportedAfterRangesBecomeAvailable() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val range = request.header("Range")!!.removePrefix("bytes=").split('-').map(String::toInt)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
                .header("Content-Range", "bytes ${range[0]}-${range[1]}/${bytes.size}")
                .body(bytes.copyOfRange(range[0], range[1] + 1).toResponseBody()).build()
        }.build()
        val part = tmp.newFile("single-prefix.part")
        part.writeText("wrong unvalidated prefix")
        java.io.File(part.path + ".streaming").writeText("1")
        ParallelHttpDownloader(client, Semaphore(4), Mutex(), connectionLimit = { 4 })
            .fetch("https://download.example/file", emptyMap(), part, 4, AtomicLong(), AtomicLong(), SpeedMeter())
        assertArrayEquals(bytes, part.readBytes())
    }

    @Test
    fun malformedRangeProbeFallsBackToAnOrdinaryGet() = runBlocking {
        val single = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.header("Range") != null) throw java.net.ProtocolException("Malformed range response")
            single.incrementAndGet()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(bytes.toResponseBody()).build()
        }.build()
        val transport = ParallelHttpDownloader(client, Semaphore(4), Mutex(), connectionLimit = { 4 })
        val part = tmp.newFile("malformed.part")
        transport.fetch("https://download.example/file", emptyMap(), part, 4, AtomicLong(), AtomicLong(), SpeedMeter())
        assertEquals(1, single.get())
        assertArrayEquals(bytes, part.readBytes())
    }

    @Test
    fun switchingFromHlsToHttpDoesNotImportTheHlsPrefix() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val range = request.header("Range")!!.removePrefix("bytes=").split('-').map(String::toInt)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
                .header("ETag", "\"stable\"")
                .header("Content-Range", "bytes ${range[0]}-${range[1]}/${bytes.size}")
                .body(bytes.copyOfRange(range[0], range[1] + 1).toResponseBody()).build()
        }.build()
        val transport = ParallelHttpDownloader(client, Semaphore(4), Mutex(), connectionLimit = { 4 })
        val part = tmp.newFile("switched.part")
        part.writeText("incompatible HLS bytes")
        java.io.File(part.path + ".idx").writeText("1 ${part.length()}")
        transport.fetch("https://download.example/file", emptyMap(), part, 4, AtomicLong(), AtomicLong(), SpeedMeter())
        assertArrayEquals(bytes, part.readBytes())
        assertTrue(!java.io.File(part.path + ".idx").exists())
    }

    @Test
    fun aChangedHlsPlaylistDoesNotReuseThePreviousCheckpoint() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            val body = when (path) {
                "/old.m3u8" -> "#EXTM3U\n#EXTINF:1,\nold-a.ts\n#EXTINF:1,\nold-b.ts\n#EXT-X-ENDLIST\n"
                "/new.m3u8" -> "#EXTM3U\n#EXTINF:1,\nnew-a.ts\n#EXTINF:1,\nnew-b.ts\n#EXT-X-ENDLIST\n"
                else -> path.removePrefix("/")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        val transfers = Semaphore(4)
        val transport = ParallelHttpDownloader(client, transfers, Mutex(), connectionLimit = { 4 })
        val downloader = DiskHlsDownloader(com.shslabs.shstube.core.extractor.HlsClient(client), transport, transfers)
        val part = tmp.newFile("hls.part")
        downloader.fetch("https://download.example/old.m3u8", emptyMap(), part, false, TaskProgress(0, 0, -1, -1))
        assertEquals("old-a.tsold-b.ts", part.readText())
        downloader.fetch("https://download.example/new.m3u8", emptyMap(), part, false, TaskProgress(0, 0, -1, -1))
        assertEquals("new-a.tsnew-b.ts", part.readText())
    }

    @Test
    fun hlsRateLimitHalvesNextBatchThenRecoversWithoutDuplicatingSegments() = runBlocking {
        val part = tmp.newFile("rate-limited.part")
        val checkpoint = java.io.File(part.path + ".idx")
        val requests = java.util.concurrent.ConcurrentLinkedQueue<Pair<Int, Int>>()
        val failures = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val segment = request.url.pathSegments.last().substringBefore('.').toIntOrNull()
            var code = 200
            val body = if (segment == null) {
                (0..8).joinToString("", "#EXTM3U\n", "#EXT-X-ENDLIST\n") { "#EXTINF:1,\n$it.ts\n" }
            } else {
                // Each batch starts after the previous batch's final checkpoint, independent of thread timing.
                requests.add(segment to checkpoint.readText().substringBefore(' ').toInt())
                if (segment == 1 && failures.getAndIncrement() == 0) code = 429
                segment.toString()
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
                .body(body.toResponseBody()).build()
        }.build()
        val transfers = Semaphore(4)
        val downloader = DiskHlsDownloader(com.shslabs.shstube.core.extractor.HlsClient(client),
            ParallelHttpDownloader(client, transfers, Mutex()), transfers)
        downloader.fetch("https://download.example/song.m3u8", emptyMap(), part, false, TaskProgress(0, 0, -1, -1), 4)
        assertEquals("012345678", part.readText())
        assertEquals(listOf(0, 1, 1, 2, 3), requests.filter { it.second == 0 }.map { it.first }.sorted())
        assertEquals(listOf(4, 5), requests.filter { it.second == 4 }.map { it.first }.sorted())
        assertEquals(listOf(6, 7, 8), requests.filter { it.second == 6 }.map { it.first }.sorted())
    }

    @Test
    fun expiredHlsPlaylistKeepsItsStatusForLinkRefresh() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(403).message("Forbidden")
                .body("expired".toResponseBody()).build()
        }.build()
        val transfers = Semaphore(4)
        val transport = ParallelHttpDownloader(client, transfers, Mutex())
        val downloader = DiskHlsDownloader(com.shslabs.shstube.core.extractor.HlsClient(client), transport, transfers)
        try {
            downloader.fetch("https://download.example/expired.m3u8", emptyMap(), tmp.newFile("expired.part"), false, TaskProgress(0, 0, -1, -1))
            org.junit.Assert.fail("An expired playlist must throw its HTTP status")
        } catch (e: HttpStatusException) {
            assertEquals(403, e.code)
        }
    }
}
