package com.progeo.luaflasher.platform

import com.progeo.lang.Lang
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toLocalDateTime
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.math.abs
import kotlin.math.floor
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

// Small replacements for JVM APIs, the same on Android and iOS.

/** Milliseconds since the epoch. */
fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

/**
 * Now in ISO 8601 with the phone's UTC offset, to the second ("2026-12-04T10:15:30+01:00"), the
 * format the stores have always written.
 */
fun nowIso(): String = isoWithOffset(Clock.System.now())

/** [millis] since the epoch like [nowIso]. */
fun isoWithOffset(instant: Instant): String {
    val zone = TimeZone.currentSystemDefault()
    val seconds = Instant.fromEpochSeconds(instant.epochSeconds)
    return seconds.toLocalDateTime(zone).toString() + zone.offsetAt(seconds).toString()
}

/** The local date and time of [millis] since the epoch. */
fun localDateTime(millis: Long): LocalDateTime =
    Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())

/** Date and time in the app's language: "04.12.2026 10:15" or "2026-12-04 10:15". */
fun formatDateTime(millis: Long): String {
    val t = localDateTime(millis)
    val time = "${t.hour.pad2()}:${t.minute.pad2()}"
    return if (Lang.german) "${t.day.pad2()}.${t.month.ordinal.plus(1).pad2()}.${t.year} $time"
    else "${t.year}-${t.month.ordinal.plus(1).pad2()}-${t.day.pad2()} $time"
}

private fun Int.pad2() = toString().padStart(2, '0')

/** A random UUID as text. */
fun randomUuid(): String = Uuid.random().toString()

private val monotonicStart = TimeSource.Monotonic.markNow()

/** Monotonic nanoseconds since the app started (for durations only). */
fun monotonicNanos(): Long = monotonicStart.elapsedNow().inWholeNanoseconds

/**
 * [this] with [decimals] digits after the decimal separator of the app's language (as
 * `"%.1f".format(x)` did), rounding half up.
 */
fun Double.fixed(decimals: Int): String {
    if (isNaN() || isInfinite()) return toString()
    var factor = 1L
    repeat(decimals) { factor *= 10 }
    val scaled = floor(abs(this) * factor + 0.5).toLong()
    val sign = if (this < 0 && scaled != 0L) "-" else ""
    val whole = scaled / factor
    val fraction = scaled % factor
    val separator = if (Lang.german) "," else "."
    return sign + whole + if (decimals > 0) separator + fraction.toString().padStart(decimals, '0') else ""
}

fun Float.fixed(decimals: Int): String = toDouble().fixed(decimals)

/** A small mutual exclusion for short, non-suspending sections (common code has no `synchronized`). */
class SpinLock {
    private val locked = AtomicBoolean(false)

    fun lock() {
        while (!locked.compareAndSet(expectedValue = false, newValue = true)) {
            // Busy wait: the sections it guards are a few list operations.
        }
    }

    fun unlock() = locked.store(false)

    inline fun <T> withLock(block: () -> T): T {
        lock()
        try {
            return block()
        } finally {
            unlock()
        }
    }
}
