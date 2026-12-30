package sollecitom.libs.swissknife.kotlin.failure.policy

import assertk.assertFailure
import assertk.assertThat
import assertk.all
import assertk.assertions.containsExactly
import assertk.assertions.each
import assertk.assertions.hasSize
import assertk.assertions.isNotNull
import assertk.assertions.prop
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
import java.util.concurrent.ExecutionException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class SuspendRethrowingAfterTests {

    // Records the cancellation the act throws, the very instance (under -ea, kotlinx hands each coroutine its own copy of a shared cancellation), and rethrows it.
    private suspend fun rethrowingInto(thrown: MutableList<CancellationException>, act: suspend () -> Unit) = try {
        act()
    } catch (cancellation: CancellationException) {
        thrown += cancellation
        throw cancellation
    }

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
    fun `a cleanup that fails`() = runTest {

        val thrown = IllegalStateException("broken")
        val cleanupFailure = IllegalStateException("the rollback failed")

        assertFailure { suspendRethrowingAfter(cleanUp = { throw cleanupFailure }) { throw thrown } }.isSameInstanceAs(thrown)
        assertThat(thrown.suppressedExceptions).containsExactly(cleanupFailure)
    }

    @Test
    fun `a cleanup that fails fatally`() = runTest {

        val thrown = IllegalStateException("broken")
        val cleanupFailure = OutOfMemoryError("no memory left")

        assertFailure { suspendRethrowingAfter(cleanUp = { throw cleanupFailure }) { throw thrown } }.isSameInstanceAs(cleanupFailure)
        assertThat(cleanupFailure.suppressedExceptions).containsExactly(thrown)
    }

    @Test
    fun `a fatal failure carried in a JDK wrapper`() = runTest {

        val outOfMemory = OutOfMemoryError("no memory left, carried by a future")
        val wrapper = ExecutionException(outOfMemory)
        var cleanedUpAfter: Throwable? = null

        assertFailure { suspendRethrowingAfter(cleanUp = { failure -> cleanedUpAfter = failure }) { throw wrapper } }.isSameInstanceAs(outOfMemory)
        assertThat(cleanedUpAfter).isSameInstanceAs(outOfMemory)
        assertThat(outOfMemory.suppressedExceptions).containsExactly(wrapper)
    }

    @Test
    fun `a return out of the block skips the cleanup`() = runTest {

        var cleanedUp = false
        suspend fun earlyOrLate(): String {
            suspendRethrowingAfter(cleanUp = { cleanedUp = true }) { return "early" }
            return "late"
        }

        val value = earlyOrLate()

        assertThat(value).isEqualTo("early")
        assertThat(cleanedUp).isFalse()
    }

    @Test
    fun `a cleanup cancelled by its caller's cancellation leaves that cancellation untouched`() = runTest {

        val started = CompletableDeferred<Unit>()
        var cleanupFinished = false
        val thrown = mutableListOf<CancellationException>()
        val completion = CompletableDeferred<Throwable?>()
        val caller = launch {
            rethrowingInto(thrown) {
                suspendRethrowingAfter(cleanUp = {
                    delay(1.seconds)
                    cleanupFinished = true
                }) {
                    started.complete(Unit)
                    awaitCancellation()
                }
            }
        }
        caller.invokeOnCompletion { cause -> completion.complete(cause) }
        started.await()

        caller.cancelAndJoin()

        assertThat(thrown).hasSize(1)
        assertThat(thrown + completion.await()).each { it.isNotNull().all { isInstanceOf<CancellationException>(); prop("suppressed") { failure -> failure.suppressed.toList() }.isEmpty() } }
        assertThat(cleanupFinished).isFalse()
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
    fun `cleanups failing while their callers are cancelled through a shared parent leave the shared cancellation untouched`() = runTest {

        val started = CompletableDeferred<Unit>()
        val thrown = mutableListOf<CancellationException>()
        val completions = mutableListOf<Throwable?>()
        val parent = launch {
            repeat(2) {
                launch {
                    rethrowingInto(thrown) {
                        suspendRethrowingAfter(cleanUp = { throw IllegalStateException("the rollback failed") }) {
                            if (it == 1) started.complete(Unit)
                            awaitCancellation()
                        }
                    }
                }.invokeOnCompletion { cause -> completions += cause }
            }
        }
        started.await()

        parent.cancelAndJoin()

        assertThat(thrown).hasSize(2)
        assertThat(thrown + completions).each { it.isNotNull().all { isInstanceOf<CancellationException>(); prop("suppressed") { failure -> failure.suppressed.toList() }.isEmpty() } }
    }

    @Test
    fun `a cleanup failing fatally while its caller is cancelled`() = runTest {

        val started = CompletableDeferred<Unit>()
        val outOfMemory = OutOfMemoryError("no memory left while rolling back")
        val outcome = CompletableDeferred<Result<Nothing>>()
        val caller = launch {
            outcome.complete(suspendCatchingEverything {
                suspendRethrowingAfter(cleanUp = { throw outOfMemory }) {
                    started.complete(Unit)
                    awaitCancellation()
                }
            })
        }
        started.await()

        caller.cancelAndJoin()

        assertThat(outcome.await().exceptionOrNull()).isSameInstanceAs(outOfMemory)
    }

    @Test
    fun `a cleanup failing with a fatal failure carried in a JDK wrapper`() = runTest {

        val thrown = IllegalStateException("broken")
        val outOfMemory = OutOfMemoryError("no memory left while rolling back, carried by a future")

        assertFailure { suspendRethrowingAfter(cleanUp = { throw ExecutionException(outOfMemory) }) { throw thrown } }.isSameInstanceAs(outOfMemory)
        assertThat(outOfMemory.suppressedExceptions).containsExactly(thrown)
    }

    @Test
    fun `a cleanup failing fatally with a fatal failure that already carries a suppressed one`() = runTest {

        val thrown = IllegalStateException("broken")
        val shared = OutOfMemoryError("no memory left, shared by many callers").apply { addSuppressed(IllegalStateException("the first caller's failure")) }

        assertFailure { suspendRethrowingAfter(cleanUp = { throw shared }) { throw thrown } }.isSameInstanceAs(shared)
        assertThat(shared.suppressedExceptions).hasSize(1)
    }

    @Test
    fun `a block failing fatally with a fatal failure that already carries a suppressed one, and a cleanup that fails`() = runTest {

        val shared = OutOfMemoryError("no memory left, shared by many callers").apply { addSuppressed(IllegalStateException("the first caller's failure")) }

        assertFailure { suspendRethrowingAfter(cleanUp = { throw IllegalStateException("the rollback failed") }) { throw shared } }.isSameInstanceAs(shared)
        assertThat(shared.suppressedExceptions).hasSize(1)
    }

    @Test
    fun `what's thrown when a cleanup fails after the caller's own cancellation`() {

        val cancellation = CancellationException("the caller was cancelled")

        val thrown = failureAfterCleanUp(cancellation, IllegalStateException("the rollback failed"), callerCancelled = true)

        assertThat(thrown).isSameInstanceAs(cancellation)
        assertThat(cancellation.suppressedExceptions).isEmpty()
    }

    @Test
    fun `a cleanup that throws an interruption leaves the thread's flag alone`() = runTest {

        val thrown = IllegalStateException("broken")

        assertFailure { suspendRethrowingAfter(cleanUp = { throw InterruptedException("interrupted while cleaning up") }) { throw thrown } }.isSameInstanceAs(thrown)
        assertThat(Thread.interrupted()).isFalse()
    }
}
