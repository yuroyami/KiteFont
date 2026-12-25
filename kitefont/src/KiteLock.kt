package io.github.yuroyami.kitefont

/** A reentrant lock. It does nothing on the web, which has one thread. Use it through [withLock]. */
internal expect class KiteLock() {
    fun lock()
    fun unlock()
}

internal inline fun <T> KiteLock.withLock(block: () -> T): T {
    lock()
    try {
        return block()
    } finally {
        unlock()
    }
}

/**
 * A stable identifier for the calling thread (0 on single-threaded targets).
 * Lets cycle guards distinguish same-thread reentrancy (a real cycle) from
 * another thread legitimately resolving the same object concurrently.
 */
internal expect fun currentThreadId(): Long
