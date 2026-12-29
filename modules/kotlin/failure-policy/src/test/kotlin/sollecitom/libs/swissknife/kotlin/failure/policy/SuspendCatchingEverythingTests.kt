package sollecitom.libs.swissknife.kotlin.failure.policy

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds

@TestInstance(PER_CLASS)
class SuspendCatchingEverythingTests {

    @Test
    fun `a block that runs out of memory`() = runTest {

        val outcome = suspendCatchingEverything { throw OutOfMemoryError("no memory left") }

        assertThat(outcome).failedThrowing<OutOfMemoryError>()
    }

    @Test
    fun `a block that runs out of memory while the caller is being stopped`() = runTest {

        var afterTheCall: Result<Nothing>? = null
        val caller = launch {
            afterTheCall = suspendCatchingEverything { runningOutOfMemoryWhenCancelled() }
        }
        runCurrent()

        caller.cancelAndJoin()

        assertThat(afterTheCall).isNotNull().failedThrowing<OutOfMemoryError>()
    }

    @Test
    fun `another failure while the caller is being stopped`() = runTest {

        var afterTheCall: Result<Nothing>? = null
        val caller = launch {
            afterTheCall = suspendCatchingEverything { failingWhenCancelled() }
        }
        runCurrent()

        caller.cancelAndJoin()

        assertThat(afterTheCall).isNull()
    }

    @Test
    fun `a cancellation thrown while the caller is still active`() = runTest {

        val task = CompletableDeferred<String>().apply { cancel() }

        val outcome = suspendCatchingEverything { task.await() }

        assertThat(outcome).failedThrowing<CancellationException>()
    }

    @Test
    fun `an interruption inside the block`() {

        var outcome: Result<Nothing>? = null
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

        val answer = dispatcher.use {
            runBlocking {
                outcome = suspendCatchingEverything { interruptedOn(dispatcher) }
                delay(10.milliseconds)
                "done"
            }
        }

        assertThat(answer).isEqualTo("done")
        assertThat(outcome).isNotNull().failedThrowing<InterruptedException>()
        assertThat(Thread.interrupted()).isFalse()
    }

    private suspend fun interruptedOn(dispatcher: CoroutineDispatcher): Nothing = withContext(dispatcher) { throw InterruptedException("interrupted") }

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
}
