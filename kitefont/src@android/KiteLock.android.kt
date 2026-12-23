package io.github.yuroyami.kitefont

import java.util.concurrent.locks.ReentrantLock

internal actual class KiteLock actual constructor() {
    private val lock = ReentrantLock()
    public actual fun lock(): Unit = lock.lock()
    public actual fun unlock(): Unit = lock.unlock()
}

internal actual fun currentThreadId(): Long = Thread.currentThread().id
