package sollecitom.libs.swissknife.kotlin.extensions.time

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.time.Clock
import kotlin.time.toJavaInstant

@TestInstance(PER_CLASS)
class ClockExtensionsTests {

    @Test
    fun `adapting a clock to a Java clock`() {

        val instant = Clock.System.now()
        val clock = Clock.fixed(instant)

        val javaClock = clock.toJavaClock()

        assertThat(javaClock.zone).isEqualTo<ZoneId>(ZoneOffset.UTC)
        assertThat(javaClock.instant()).isEqualTo(instant.toJavaInstant())
    }
}
