package com.shslabs.shstube.core.data.music

/** Controller-thread ownership of restoration. A user mutation immediately lifts write suppression. */
class MusicQueueEpoch {
    var revision: Long = 0
        private set
    private var restoring: Long? = null
    val suppressPersistence: Boolean get() = restoring != null

    fun beginRestore(): Long = revision.also { restoring = it }
    fun isCurrent(epoch: Long): Boolean = epoch == revision
    fun changed() { revision++; restoring = null }
    fun finishRestore(epoch: Long) { if (restoring == epoch) restoring = null }
}
