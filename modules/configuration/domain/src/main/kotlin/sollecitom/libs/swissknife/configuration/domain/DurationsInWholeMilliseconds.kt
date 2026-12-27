package sollecitom.libs.swissknife.configuration.domain

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * The timeouts a client library taking whole milliseconds in an `Int` can honour: at least `1ms`, since less becomes 0, which such libraries read as no timeout at all, and at most `Int.MAX_VALUE` milliseconds, beyond which the value overflows.
 * Pulsar's client and the Postgres driver both take theirs this way.
 */
val durationsInWholeMilliseconds: ClosedRange<Duration> = 1.milliseconds..Int.MAX_VALUE.milliseconds
