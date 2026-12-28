package sollecitom.libs.swissknife.kotlin.extensions.time

import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import java.time.Clock as JavaClock

/** Creates a clock that always returns the given [instant]. Useful for testing. */
fun Clock.Companion.fixed(instant: Instant): Clock = FixedInstantClock(instant)

/** Adapts this Kotlin [Clock] to a [java.time.Clock], for Java APIs that take one. Its zone is UTC, so nothing it feeds depends on the machine's time zone. */
fun Clock.toJavaClock(): JavaClock = JavaClockAdapter(clock = this, zone = ZoneOffset.UTC)

private class FixedInstantClock(val instant: Instant) : Clock {

    override fun now() = instant
}

private class JavaClockAdapter(private val clock: Clock, private val zone: ZoneId) : JavaClock() {

    override fun getZone() = zone

    override fun withZone(zone: ZoneId): JavaClock = JavaClockAdapter(clock, zone)

    override fun instant() = clock.now().toJavaInstant()
}
