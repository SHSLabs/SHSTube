package com.shslabs.shstube.core.common

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Bounded in-memory TTL results with single-flight requests. Session/header identity belongs in [K]. */
class RequestCache<K : Any, V>(private val capacity: Int = 32) {
    init { require(capacity > 0) }
    private data class Saved<V>(val value: V, val until: Long)
    private class Pending<V>(val fresh: Boolean) {
        val result = CompletableDeferred<V>()
    }
    private val saved = LinkedHashMap<K, Saved<V>>(capacity, 0.75f, true)
    private val pending = mutableMapOf<K, Pending<V>>()
    private val permits = Semaphore(4)
    private val lock = Any()

    suspend fun get(key: K, forceRefresh: Boolean = false, ttlMillis: (V) -> Long, load: suspend () -> V): V {
        while (true) {
            var owner = false
            val task = synchronized(lock) {
                val now = System.nanoTime() / 1_000_000
                saved.entries.removeAll { it.value.until <= now }
                if (forceRefresh) saved.remove(key)
                saved[key]?.let { return it.value }
                pending[key]?.takeIf { !forceRefresh || it.fresh }
                    ?: Pending<V>(forceRefresh).also { pending[key] = it; owner = true }
            }
            if (!owner) {
                try {
                    return task.result.await()
                } catch (e: CancellationException) {
                    // Losing the loading caller must not cancel another active consumer.
                    currentCoroutineContext().ensureActive()
                    synchronized(lock) { pending.remove(key, task) }
                    continue
                }
            }
            try {
                val value = permits.withPermit { load() }
                synchronized(lock) {
                    // A fresh request or clear() may have superseded this load while it was running.
                    if (pending[key] === task) {
                        val ttl = ttlMillis(value).coerceAtLeast(0)
                        if (ttl > 0) saved[key] = Saved(value, System.nanoTime() / 1_000_000 + ttl)
                        while (saved.size > capacity) saved.remove(saved.keys.first())
                    }
                }
                task.result.complete(value)
                return value
            } catch (e: CancellationException) {
                task.result.cancel(e)
                throw e
            } catch (e: Throwable) {
                task.result.completeExceptionally(e)
                throw e
            } finally {
                synchronized(lock) { pending.remove(key, task) }
            }
        }
    }

    fun clear() = synchronized(lock) {
        saved.clear()
        pending.clear()
    }
}
