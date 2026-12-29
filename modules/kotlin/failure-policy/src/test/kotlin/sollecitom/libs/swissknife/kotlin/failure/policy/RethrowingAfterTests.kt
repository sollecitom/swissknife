package sollecitom.libs.swissknife.kotlin.failure.policy

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isSameInstanceAs
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class RethrowingAfterTests {

    @Test
    fun `a block that returns`() {

        var cleanedUpAfter: Throwable? = null

        val value = rethrowingAfter(cleanUp = { failure -> cleanedUpAfter = failure }) { "value" }

        assertThat(value).isEqualTo("value")
        assertThat(cleanedUpAfter).isNull()
    }

    @Test
    fun `a block that throws`() {

        val thrown = IllegalStateException("broken")
        var cleanedUpAfter: Throwable? = null

        assertFailure { rethrowingAfter(cleanUp = { failure -> cleanedUpAfter = failure }) { throw thrown } }.isSameInstanceAs(thrown)
        assertThat(cleanedUpAfter).isSameInstanceAs(thrown)
    }

    @Test
    fun `a block that throws an error`() {

        val thrown = AssertionError("not as expected")
        var cleanedUpAfter: Throwable? = null

        assertFailure { rethrowingAfter(cleanUp = { failure -> cleanedUpAfter = failure }) { throw thrown } }.isSameInstanceAs(thrown)
        assertThat(cleanedUpAfter).isSameInstanceAs(thrown)
    }

    @Test
    fun `a cleanup that fails fatally`() {

        val thrown = IllegalStateException("broken")
        val cleanupFailure = OutOfMemoryError("no memory left")

        assertFailure { rethrowingAfter(cleanUp = { throw cleanupFailure }) { throw thrown } }.isSameInstanceAs(thrown)
        assertThat(thrown.suppressedExceptions).containsExactly(cleanupFailure)
    }

    @Test
    fun `a block that suspends`() = runTest {

        val value = rethrowingAfter(cleanUp = {}) {
            delay(1.seconds)
            "value"
        }

        assertThat(value).isEqualTo("value")
    }
}
