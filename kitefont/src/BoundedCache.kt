package io.github.yuroyami.kitefont

/**
 * Values that were made before, for threads to share. It starts again when it holds [LIMIT] values,
 * so a font of many thousand glyphs does not keep them all.
 */
internal class BoundedCache<K, V : Any> {
    private val values = HashMap<K, V?>()
    private val lock = KiteLock()

    val size: Int get() = lock.withLock { values.size }

    /** The value of [key]. [make] runs outside the lock, so two threads can make the same value. */
    fun getOrMake(key: K, make: () -> V?): V? {
        lock.withLock { if (values.containsKey(key)) return values[key] }
        val made = make()
        lock.withLock {
            if (values.size >= LIMIT) values.clear()
            values[key] = made
        }
        return made
    }

    companion object {
        const val LIMIT: Int = 2048
    }
}
