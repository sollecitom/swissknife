package sollecitom.libs.swissknife.core.test.utils.stubs

import sollecitom.libs.swissknife.core.utils.TimeGenerator
import kotlin.time.Instant
import kotlin.time.Duration

context(time: TimeGenerator)
val Duration.ago: Instant
    get() = time.now() - this

context(time: TimeGenerator)
val Duration.fromNow: Instant
    get() = time.now() + this