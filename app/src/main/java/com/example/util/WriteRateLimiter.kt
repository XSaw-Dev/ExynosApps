package com.example.util

/**
 * Sliding-window client-side write rate limiter to protect Firebase Firestore
 * from accidental double-taps, rapid message bursts, and quota overload.
 */
class WriteRateLimiter(
    private val minIntervalMs: Long = 1200L,
    private val windowMs: Long = 15_000L,
    private val maxWritesPerWindow: Int = 6
) {
    private val recentTimestamps = ArrayDeque<Long>()

    sealed interface Decision {
        data object Allowed : Decision
        data class Throttled(val waitMillis: Long) : Decision
    }

    @Synchronized
    fun tryAcquire(nowMs: Long): Decision {
        while (recentTimestamps.isNotEmpty() && nowMs - recentTimestamps.first() > windowMs) {
            recentTimestamps.removeFirst()
        }
        val last = recentTimestamps.lastOrNull()
        if (last != null && nowMs - last < minIntervalMs) {
            val wait = minIntervalMs - (nowMs - last)
            return Decision.Throttled(wait)
        }
        if (recentTimestamps.size >= maxWritesPerWindow) {
            val oldest = recentTimestamps.first()
            val wait = (windowMs - (nowMs - oldest)).coerceAtLeast(minIntervalMs)
            return Decision.Throttled(wait)
        }
        recentTimestamps.addLast(nowMs)
        return Decision.Allowed
    }
}
