package sollecitom.libs.swissknife.kotlin.extensions.throwables

import assertk.assertThat
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.assertions.succeededWithResult
import kotlin.coroutines.cancellation.CancellationException

@TestInstance(PER_CLASS)
class CatchingFailuresTests {

    @Test
    fun `running a block that returns`() {

        val outcome = catchingFailures { "value" }

        assertThat(outcome).succeededWithResult("value")
    }

    @Test
    fun `running a block that throws an exception`() {

        val thrown = IllegalStateException("broken")

        val outcome = catchingFailures { throw thrown }

        assertThat(outcome).failedThrowing<IllegalStateException>().isSameInstanceAs(thrown)
    }

    @Test
    fun `running a block that fails an assertion`() {

        val thrown = AssertionError("not as expected")

        val outcome = catchingFailures { throw thrown }

        assertThat(outcome).failedThrowing<AssertionError>().isSameInstanceAs(thrown)
    }

    @Test
    fun `running a block that reaches code not implemented yet`() {

        val outcome = catchingFailures { TODO("not implemented yet") }

        assertThat(outcome).failedThrowing<NotImplementedError>()
    }

    @Test
    fun `running a block that runs out of memory`() {

        val attempt = runCatching { catchingFailures { throw OutOfMemoryError("no memory left") } }

        assertThat(attempt).failedThrowing<OutOfMemoryError>()
    }

    @Test
    fun `running a block that fails to link a class`() {

        val attempt = runCatching { catchingFailures { throw NoClassDefFoundError("missing") } }

        assertThat(attempt).failedThrowing<NoClassDefFoundError>()
    }

    @Test
    fun `running a block that is cancelled`() {

        val attempt = runCatching { catchingFailures { throw CancellationException("cancelled") } }

        assertThat(attempt).failedThrowing<CancellationException>()
    }

    @Test
    fun `running a block that is interrupted`() {

        val outcome = catchingFailures { throw InterruptedException("interrupted") }
        val interruptFlagSet = Thread.interrupted()

        assertThat(outcome).failedThrowing<InterruptedException>()
        assertThat(interruptFlagSet).isTrue()
    }
}
