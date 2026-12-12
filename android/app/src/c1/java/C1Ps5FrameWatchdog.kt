package com.c1cloudstation.ps5

/** Times are monotonic milliseconds. Wake-up discovery runs before this watchdog starts. */
internal class C1Ps5FrameWatchdog(private val startedAt: Long) {
    private var frames = 0
    private var lastFrameAt: Long? = null

    fun stalled(now: Long, framesToSurface: Int): Boolean {
        if (frames != framesToSurface) {
            frames = framesToSurface
            lastFrameAt = now
        }
        val lastFrame = lastFrameAt
        return if (lastFrame == null) now - startedAt >= 20_000
               else now - lastFrame >= 8_000
    }
}
