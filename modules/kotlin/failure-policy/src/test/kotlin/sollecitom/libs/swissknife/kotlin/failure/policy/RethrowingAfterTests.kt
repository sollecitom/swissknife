package sollecitom.libs.swissknife.kotlin.failure.policy

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isSameInstanceAs
import assertk.assertions.prop
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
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

        val attempt = runCatching { rethrowingAfter(cleanUp = { failure -> cleanedUpAfter = failure }) { throw thrown } }

        assertThat(attempt).failedThrowing<IllegalStateException>().isSameInstanceAs(thrown)
        assertThat(cleanedUpAfter).isSameInstanceAs(thrown)
    }

    @Test
    fun `a block that throws an error`() {

        val thrown = AssertionError("not as expected")
        var cleanedUpAfter: Throwable? = null

        val attempt = runCatching { rethrowingAfter(cleanUp = { failure -> cleanedUpAfter = failure }) { throw thrown } }

        assertThat(attempt).failedThrowing<AssertionError>().isSameInstanceAs(thrown)
        assertThat(cleanedUpAfter).isSameInstanceAs(thrown)
    }

    @Test
    fun `a cleanup that fails fatally`() {

        val thrown = IllegalStateException("broken")
        val cleanupFailure = OutOfMemoryError("no memory left")

        val attempt = runCatching { rethrowingAfter(cleanUp = { throw cleanupFailure }) { throw thrown } }

        assertThat(attempt).failedThrowing<IllegalStateException>().prop(Throwable::suppressedExceptions).containsExactly(cleanupFailure)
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
