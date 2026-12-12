package com.shslabs.shstube.core.data.music

import com.shslabs.shstube.core.model.MusicSource
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

/** One singleton per process. A provider mutex bounds concurrency and shares cooldowns across hosts. */
class ProviderRequestScheduler(
    private val clock: MusicClock = systemMusicClock,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val jitter: (Long) -> Long = { Random.nextLong(it / 4 + 1) },
) {
    private class Lane {
        val mutex = Mutex()
        val media = kotlinx.coroutines.sync.Semaphore(2)
        var nextAt = 0L
        @Volatile var cooldown = 0L
        var failures = 0
    }
    private val lanes = MusicSource.entries.associateWith { Lane() }
    /** Audius host attempts share one budget. 429/denials are returned, never hidden by host failover. */
    suspend fun execute(source: MusicSource, maxAttempts: Int = 3, request: suspend () -> MusicHttpResponse): MusicHttpResponse {
        require(maxAttempts in 1..3)
        val lane = lanes.getValue(source)
        return lane.mutex.withLock {
            var lastFailure: IOException? = null
            repeat(maxAttempts) { attempt ->
                while (true) {
                    val waitMs = maxOf(lane.nextAt, lane.cooldown) - clock.nowMs()
                    if (waitMs <= 0) break
                    sleep(waitMs)
                }
                if (source == MusicSource.MUSICBRAINZ) lane.nextAt = musicDeadline(clock.nowMs(), 1000)
                val response = try { request() } catch (e: IOException) {
                    lastFailure = e
                    lane.failures++
                    val backoff = backoff(attempt)
                    synchronized(lane) {
                        lane.cooldown = maxOf(lane.cooldown, musicDeadline(clock.nowMs(), backoff))
                        if (lane.failures >= 3) lane.cooldown = maxOf(lane.cooldown, musicDeadline(clock.nowMs(), 30_000))
                    }
                    if (attempt == maxAttempts - 1) throw e
                    return@repeat
                }
                if (response.code == 429 || response.code in 500..599) {
                    lane.failures++
                    val waitMs = maxOf(retryAfterMs(response.header("Retry-After"), clock.nowMs()) ?: 0, backoff(attempt))
                    synchronized(lane) {
                        lane.cooldown = maxOf(lane.cooldown, musicDeadline(clock.nowMs(), waitMs))
                        if (lane.failures >= 3) lane.cooldown = maxOf(lane.cooldown, musicDeadline(clock.nowMs(), 30_000))
                    }
                    // Audius caller must see the throttle instead of selecting another discovery host.
                    if ((source == MusicSource.AUDIUS && response.code == 429) || attempt == maxAttempts - 1) return@withLock response
                } else {
                    lane.failures = 0
                    return@withLock response
                }
            }
            throw lastFailure ?: IOException("Music retry budget exhausted")
        }
    }
    /** Media requests use the same lane/cooldown as metadata, including response-body lifetime. */
    suspend fun acquireMedia(source: MusicSource): () -> Unit {
        val lane = lanes.getValue(source)
        lane.media.acquire()
        try {
            while (true) {
                val wait = lane.cooldown - clock.nowMs()
                if (wait <= 0) break
                sleep(wait)
            }
        } catch (error: Throwable) {
            lane.media.release()
            throw error
        }
        return { lane.media.release() }
    }

    /** Called while the media request owns the lane. Never rotate hosts on a throttle/denial. */
    fun mediaResponse(source: MusicSource, code: Int, retryAfter: String?) {
        if (code == 429 || code in 500..599) {
            val lane = lanes.getValue(source)
            synchronized(lane) {
                lane.cooldown = maxOf(lane.cooldown, musicDeadline(clock.nowMs(),
                    maxOf(1_000, retryAfterMs(retryAfter, clock.nowMs()) ?: 0)))
            }
        }
    }

    private fun backoff(attempt: Int): Long = (1000L shl attempt).let { it + jitter(it).coerceAtLeast(0) }
}
