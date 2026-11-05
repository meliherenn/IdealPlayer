package com.idealplayer.app.core.common

import android.os.Debug
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Opt-in benchmark counters, guarded by a false BuildConfig flag in normal builds. */
internal object CompositionMetrics {
    @Volatile var enabled = false
        private set
    private val counters = ConcurrentHashMap<String, AtomicLong>()

    fun reset() {
        enabled = true
        counters.clear()
    }

    fun stop() { enabled = false }

    fun count(name: String) {
        if (enabled) counters.getOrPut(name) { AtomicLong() }.incrementAndGet()
    }

    fun gauge(name: String, value: Long) {
        if (enabled) counters.getOrPut(name) { AtomicLong() }.set(value)
    }

    fun beginCpu(): Long = if (enabled) Debug.threadCpuTimeNanos() else 0L

    fun endCpu(name: String, start: Long) {
        if (enabled && start != 0L) {
            counters.getOrPut("$name.cpu_ns") { AtomicLong() }
                .addAndGet((Debug.threadCpuTimeNanos() - start).coerceAtLeast(0))
        }
    }

    fun snapshot(): Map<String, Long> = counters.mapValues { it.value.get() }.toSortedMap()
}
