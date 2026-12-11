package com.shslabs.shstube.core.common

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RequestCacheTest {
    @Test
    fun cancellingTheLoadingCallerLetsAnActiveWaiterReload() = runBlocking {
        val cache = RequestCache<String, String>()
        val blocked = CompletableDeferred<String>()
        val owner = async(start = CoroutineStart.UNDISPATCHED) {
            cache.get("video", ttlMillis = { 60_000 }) { blocked.await() }
        }
        val waiter = async(start = CoroutineStart.UNDISPATCHED) {
            cache.get("video", ttlMillis = { 60_000 }) { "reloaded" }
        }
        owner.cancelAndJoin()
        assertEquals("reloaded", waiter.await())
        assertEquals("reloaded", cache.get("video", ttlMillis = { 60_000 }) { error("Already cached") })
    }

    @Test
    fun forcedRefreshDoesNotJoinOrGetOverwrittenByAnOrdinaryLoad() = runBlocking {
        val cache = RequestCache<String, String>()
        val blocked = CompletableDeferred<String>()
        val ordinary = async(start = CoroutineStart.UNDISPATCHED) {
            cache.get("video", ttlMillis = { 60_000 }) { blocked.await() }
        }
        assertEquals("fresh", cache.get("video", forceRefresh = true, ttlMillis = { 60_000 }) { "fresh" })
        blocked.complete("stale")
        assertEquals("stale", ordinary.await())
        assertEquals("fresh", cache.get("video", ttlMillis = { 60_000 }) { error("Already cached") })
    }

    @Test
    fun clearingTheCachePreventsAnOlderLoadFromRepopulatingIt() = runBlocking {
        val cache = RequestCache<String, String>()
        val blocked = CompletableDeferred<String>()
        val ordinary = async(start = CoroutineStart.UNDISPATCHED) {
            cache.get("video", ttlMillis = { 60_000 }) { blocked.await() }
        }
        cache.clear()
        blocked.complete("before update")
        ordinary.await()
        assertEquals("after update", cache.get("video", ttlMillis = { 60_000 }) { "after update" })
    }

    @Test
    fun concurrentFreshRequestsShareTheirFreshLoad() = runBlocking {
        val cache = RequestCache<String, String>()
        val blocked = CompletableDeferred<String>()
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            cache.get("video", forceRefresh = true, ttlMillis = { 60_000 }) { blocked.await() }
        }
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            cache.get("video", forceRefresh = true, ttlMillis = { 60_000 }) { error("Should share the fresh load") }
        }
        blocked.complete("fresh")
        assertEquals("fresh", first.await())
        assertEquals("fresh", second.await())
    }
}
