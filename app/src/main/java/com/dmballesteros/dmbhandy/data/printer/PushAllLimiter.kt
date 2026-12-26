package com.dmballesteros.dmbhandy.data.printer

import android.os.SystemClock
import javax.inject.Inject
import javax.inject.Singleton

private const val MIN_INTERVAL_MILLIS = 5 * 60 * 1000L

/** Building a full report is slow for a P1, so ask each printer at most once every 5 minutes. */
@Singleton
class PushAllLimiter internal constructor(private val now: () -> Long) {
    @Inject
    constructor() : this(SystemClock::elapsedRealtime)

    private val lastSent = mutableMapOf<String, Long>()

    /** True if a request may be sent now, in which case it counts as sent. */
    @Synchronized
    fun tryAcquire(serial: String): Boolean {
        val time = now()
        val last = lastSent[serial]
        if (last != null && time - last < MIN_INTERVAL_MILLIS) return false
        lastSent[serial] = time
        return true
    }

    /** 0 if a request may be sent now. */
    @Synchronized
    fun millisUntilAllowed(serial: String): Long {
        val last = lastSent[serial] ?: return 0
        return (last + MIN_INTERVAL_MILLIS - now()).coerceAtLeast(0)
    }
}
