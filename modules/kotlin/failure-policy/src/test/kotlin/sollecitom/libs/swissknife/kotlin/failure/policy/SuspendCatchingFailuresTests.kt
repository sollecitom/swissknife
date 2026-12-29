package sollecitom.libs.swissknife.kotlin.failure.policy

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.assertions.succeededWithResult
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/*
 * Each cancellation case checks whether the statement after the policy call ran, through a value only that statement sets:
 * kotlinx.coroutines completes a cancelled coroutine exceptionally even when its body returns, so the job's final state can't tell a policy that rethrows from one that returns.
 */
@TestInstance(PER_CLASS)
class SuspendCatchingFailuresTests {

    @Test
    fun `running a block that returns`() = runTest {

        val outcome = suspendCatchingFailures { "value" }

        assertThat(outcome).succeededWithResult("value")
    }

    @Test
    fun `running a block that throws`() = runTest {

        val thrown = IllegalStateException("broken")

        val outcome = suspendCatchingFailures { throw thrown }

        assertThat(outcome).failedThrowing<IllegalStateException>().isSameInstanceAs(thrown)
    }

    @Test
    fun `a timeout expiring inside the block`() = runTest {

        val outcome = suspendCatchingFailures { withTimeout(1.seconds) { delay(2.seconds) } }

        assertThat(outcome).failedThrowing<TimeoutCancellationException>()
    }

    @Test
    fun `the caller cancelled while the block runs`() = runTest {

        var afterTheCall: Result<Nothing>? = null
        val caller = launch {
            afterTheCall = suspendCatchingFailures { awaitCancellation() }
        }
        runCurrent()

        caller.cancelAndJoin()

        assertThat(afterTheCall).isNull()
    }

    @Test
    fun `a timeout around the policy while the block fails for another reason`() = runTest {

        var afterTheCall: Result<Nothing>? = null

        val attempt = runCatching {
            withTimeout(1.seconds) {
                afterTheCall = suspendCatchingFailures { failingWhenCancelled() }
            }
        }

        assertThat(attempt).failedThrowing<TimeoutCancellationException>()
        assertThat(afterTheCall).isNull()
    }

    @Test
    fun `a timeout around the policy that gives null on expiry`() = runTest {

        var afterTheCall: Result<Nothing>? = null

        val value = withTimeoutOrNull(1.seconds) {
            afterTheCall = suspendCatchingFailures { awaitCancellation() }
            "value"
        }

        assertThat(value).isNull()
        assertThat(afterTheCall).isNull()
    }

    @Test
    fun `awaiting a task cancelled elsewhere`() = runTest {

        val task = CompletableDeferred<String>().apply { cancel() }

        val outcome = suspendCatchingFailures { task.await() }

        assertThat(outcome).failedThrowing<CancellationException>()
    }

    @Test
    fun `a child failing inside a scope in the block`() = runTest {

        val outcome = suspendCatchingFailures { coroutineScope { launch { error("boom") } } }

        assertThat(outcome).failedThrowing<IllegalStateException>()
    }

    @Test
    fun `another failure while the caller is being cancelled`() = runTest {

        var afterTheCall: Result<Nothing>? = null
        val caller = launch {
            afterTheCall = suspendCatchingFailures { failingWhenCancelled() }
        }
        runCurrent()

        caller.cancelAndJoin()

        assertThat(afterTheCall).isNull()
        assertThat(caller.isCancelled).isTrue()
    }

    @Test
    fun `an interruption inside the block`() {

        var outcome: Result<Nothing>? = null
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

        val answer = dispatcher.use {
            runBlocking {
                outcome = suspendCatchingFailures { interruptedOn(dispatcher) }
                delay(10.milliseconds)
                "done"
            }
        }

        assertThat(answer).isEqualTo("done")
        assertThat(outcome).isNotNull().failedThrowing<InterruptedException>()
        assertThat(Thread.interrupted()).isFalse()
    }

    @Test
    fun `a block that runs out of memory`() = runTest {

        val attempt = runCatching { suspendCatchingFailures { throw OutOfMemoryError("no memory left") } }

        assertThat(attempt).failedThrowing<OutOfMemoryError>()
    }

    @Test
    fun `a block that fails to link a class`() = runTest {

        val attempt = runCatching { suspendCatchingFailures { throw NoClassDefFoundError("missing") } }

        assertThat(attempt).failedThrowing<NoClassDefFoundError>()
    }

    @Test
    fun `a fatal failure while the caller is being cancelled`() = runTest {

        var escaped: Throwable? = null
        val caller = launch {
            escaped = runCatching { suspendCatchingFailures { runningOutOfMemoryWhenCancelled() } }.exceptionOrNull()
        }
        runCurrent()

        caller.cancelAndJoin()

        assertThat(escaped).isNotNull().isInstanceOf<OutOfMemoryError>()
    }

    private suspend fun failingWhenCancelled(): Nothing = try {
        awaitCancellation()
    } finally {
        throw IOException("closed by the cancellation")
    }

    private suspend fun runningOutOfMemoryWhenCancelled(): Nothing = try {
        awaitCancellation()
    } finally {
        throw OutOfMemoryError("no memory left")
    }

    private suspend fun interruptedOn(dispatcher: CoroutineDispatcher): Nothing = withContext(dispatcher) { throw InterruptedException("interrupted") }
}
