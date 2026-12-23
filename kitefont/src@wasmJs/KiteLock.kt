package io.github.yuroyami.kitefont

/** Single-threaded target: locking is a no-op. */
internal actual class KiteLock actual constructor() {
    public actual fun lock() {}
    public actual fun unlock() {}
}

internal actual fun currentThreadId(): Long = 0L
