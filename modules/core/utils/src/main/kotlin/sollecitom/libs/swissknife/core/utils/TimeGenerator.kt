package sollecitom.libs.swissknife.core.utils

import kotlin.time.Clock

/** Provides the clock. A Java API that needs a `java.time.Clock` gets one from it with `toJavaClock()`, at that edge. */
interface TimeGenerator {

    val clock: Clock

    fun now() = clock.now()
}
