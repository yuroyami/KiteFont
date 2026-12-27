package io.github.yuroyami.kitefont

/**
 * Values that were made before, for threads to share. It starts again when it holds [LIMIT] values or
 * [WEIGHT_LIMIT] of their [weight] together, so a font of many thousand glyphs does not keep them all.
 */
internal class BoundedCache<K, V : Any>(private val weight: (V) -> Int = { 1 }) {
    private val values = HashMap<K, V?>()
    private var held = 0L
    private val lock = KiteLock()

    val size: Int get() = lock.withLock { values.size }

    /** The value of [key]. [make] runs outside the lock, so two threads can make the same value. */
    fun getOrMake(key: K, make: () -> V?): V? {
        lock.withLock { if (values.containsKey(key)) return values[key] }
        val made = make()
        val more = if (made == null) 0 else weight(made)
        lock.withLock {
            // Another thread can have made it in the meantime.
            if (values.containsKey(key)) return values[key]
            if (values.size >= LIMIT || held + more > WEIGHT_LIMIT) { values.clear(); held = 0 }
            values[key] = made
            held += more
        }
        return made
    }

    companion object {
        const val LIMIT: Int = 2048

        /** For a path, the weight is its number of segments. */
        const val WEIGHT_LIMIT: Int = 200_000
    }
}
