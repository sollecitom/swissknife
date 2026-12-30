package sollecitom.libs.swissknife.kotlin.failure.policy

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class SuspendRethrowingAfterTests {

    @Test
    fun `a block that returns`() = runTest {

        var cleanedUpAfter: Throwable? = null

        val value = suspendRethrowingAfter(cleanUp = { failure -> cleanedUpAfter = failure }) { "value" }

        assertThat(value).isEqualTo("value")
        assertThat(cleanedUpAfter).isNull()
    }

    @Test
    fun `a block that throws, with a cleanup that suspends`() = runTest {

        val thrown = IllegalStateException("broken")
        var cleanedUpAfter: Throwable? = null

        assertFailure {
            suspendRethrowingAfter(cleanUp = { failure ->
                delay(1.seconds)
                cleanedUpAfter = failure
            }) { throw thrown }
        }.isSameInstanceAs(thrown)
        assertThat(cleanedUpAfter).isSameInstanceAs(thrown)
    }

    @Test
    fun `a block that fails fatally`() = runTest {

        val thrown = OutOfMemoryError("no memory left")
        var cleanedUpAfter: Throwable? = null

        assertFailure { suspendRethrowingAfter(cleanUp = { failure -> cleanedUpAfter = failure }) { throw thrown } }.isSameInstanceAs(thrown)
        assertThat(cleanedUpAfter).isSameInstanceAs(thrown)
    }

    @Test
    fun `a cleanup that fails, fatally or not`() = runTest {

        val thrown = IllegalStateException("broken")
        val cleanupFailure = OutOfMemoryError("no memory left")

        assertFailure { suspendRethrowingAfter(cleanUp = { throw cleanupFailure }) { throw thrown } }.isSameInstanceAs(thrown)
        assertThat(thrown.suppressedExceptions).containsExactly(cleanupFailure)
    }

    @Test
    fun `a cleanup that rethrows the failure it was given`() = runTest {

        val thrown = IllegalStateException("broken")

        assertFailure { suspendRethrowingAfter(cleanUp = { failure -> throw failure }) { throw thrown } }.isSameInstanceAs(thrown)
        assertThat(thrown.suppressedExceptions).isEmpty()
    }

    @Test
    fun `a caller cancelled while the block suspends`() = runTest {

        val started = CompletableDeferred<Unit>()
        val cleanedUpAfter = CompletableDeferred<Throwable>()
        var cancellationRethrown = false
        val caller = launch {
            try {
                suspendRethrowingAfter(cleanUp = { failure -> withContext(NonCancellable) { delay(1.seconds); cleanedUpAfter.complete(failure) } }) {
                    started.complete(Unit)
                    awaitCancellation()
                }
            } catch (cancellation: CancellationException) {
                cancellationRethrown = true
                throw cancellation
            }
        }
        started.await()

        caller.cancelAndJoin()

        assertThat(cleanedUpAfter.await()).isInstanceOf<CancellationException>()
        assertThat(cancellationRethrown).isTrue()
    }

    @Test
    fun `a cleanup that throws an interruption leaves the thread's flag alone`() = runTest {

        val thrown = IllegalStateException("broken")

        assertFailure { suspendRethrowingAfter(cleanUp = { throw InterruptedException("interrupted while cleaning up") }) { throw thrown } }.isSameInstanceAs(thrown)
        assertThat(Thread.interrupted()).isFalse()
    }
}
