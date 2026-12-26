package com.dmballesteros.dmbhandy.data.printer

import com.dmballesteros.dmbhandy.data.mqtt.MqttFailure
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen

// Quick at first, for a short Wi-Fi drop. Slower later, for a printer that is switched off.
private val WAITS_MILLIS = listOf(2_000L, 5_000L, 10_000L, 30_000L)

/**
 * Connects again whenever the connection drops or the printer can't be reached. Other failures, such
 * as a wrong access code, would only happen again, so they still end the flow.
 *
 * [onWait] is told what went wrong and how long we wait before the next try.
 */
fun <T> Flow<T>.reconnecting(onWait: suspend (failure: MqttFailure, waitMillis: Long) -> Unit): Flow<T> = flow {
    var failures = 0
    emitAll(
        this@reconnecting
            .onEach { failures = 0 }
            .retryWhen { problem, _ ->
                if (problem !is MqttFailure || !problem.isTemporary) return@retryWhen false
                val wait = WAITS_MILLIS[failures.coerceAtMost(WAITS_MILLIS.lastIndex)]
                failures++
                onWait(problem, wait)
                delay(wait)
                true
            },
    )
}

private val MqttFailure.isTemporary
    get() = this is MqttFailure.Unreachable || this is MqttFailure.ConnectionLost
