package sollecitom.libs.swissknife.core.domain.lifecycle

import assertk.Assert
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isInstanceOf
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import assertk.assertions.messageContains
import assertk.assertions.single
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.logger.test.utils.hasMessagesContaining
import sollecitom.libs.swissknife.logger.test.utils.withCapturedLogs
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.util.concurrent.Executors
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class StandardLifecycleManagerTests : LifecycleManager by LifecycleManager.standard {

    @Test
    fun `shutting down components when an earlier one fails to stop`() = runTest {

        val failing = FailingComponent(IllegalStateException("Boom"))
        val later = StoppingComponent()

        val attempt = suspendCatchingFailures {
            stopAll {
                failing.shutdown()
                later.shutdown()
            }
        }

        assertThat(attempt).failedThrowing<ShutdownFailedException>()
        assertThat(later.stopped).isTrue()
    }

    @Test
    fun `shutting down components when an earlier one isn't implemented yet`() = runTest {

        val unfinished = UnfinishedComponent()
        val later = StoppingComponent()

        val attempt = suspendCatchingFailures {
            stopAll {
                unfinished.shutdown()
                later.shutdown()
            }
        }

        assertThat(attempt).failedThrowing<ShutdownFailedException>().suppressedFailures().single().isInstanceOf<NotImplementedError>()
        assertThat(later.stopped).isTrue()
    }

    @Test
    fun `shutting down a blocking component after one interrupted on another thread`() = runTest {

        val interrupted = InterruptedElsewhereComponent()
        val blocking = BlockingComponent()

        val attempt = interrupted.use {
            suspendCatchingFailures {
                stopAll {
                    interrupted.shutdown()
                    blocking.shutdown()
                }
            }
        }

        assertThat(attempt).failedThrowing<ShutdownFailedException>().suppressedFailures().single().isInstanceOf<InterruptedException>()
        assertThat(blocking.stopped).isTrue()
    }

    @Test
    fun `shutting down components when several fail to stop`() = runTest {

        val firstFailure = IllegalStateException("Boom")
        val secondFailure = IllegalArgumentException("Bang")
        val first = FailingComponent(firstFailure)
        val second = AnotherFailingComponent(secondFailure)

        val attempt = suspendCatchingFailures {
            stopAll {
                first.shutdown()
                second.shutdown()
            }
        }

        val shutdownFailure = assertThat(attempt).failedThrowing<ShutdownFailedException>()
        shutdownFailure.messageContains(FailingComponent::class.java.name)
        shutdownFailure.messageContains(AnotherFailingComponent::class.java.name)
        shutdownFailure.suppressedFailures().containsExactlyInAnyOrder(firstFailure, secondFailure)
    }

    @Test
    fun `shutting down a component named after a type it stands for`() = runTest {

        val client = ThirdPartyClientImplementation()

        val (_, logs) = withCapturedLogs(loggerName = ThirdPartyClient::class.java.name) { stopAll { stopping(client, namedAfter = ThirdPartyClient::class) { close() } } }

        assertThat(client.closed).isTrue()
        assertThat(logs).hasMessagesContaining("Stopping", "Stopped")
    }

    @Test
    fun `shutting down a component whose stopping times out`() = runTest {

        val timingOut = TimingOutComponent()
        val later = StoppingComponent()

        val attempt = suspendCatchingFailures {
            stopAll {
                timingOut.shutdown()
                later.shutdown()
            }
        }

        assertThat(attempt).failedThrowing<ShutdownFailedException>().suppressedFailures().single().isInstanceOf<TimeoutCancellationException>()
        assertThat(later.stopped).isTrue()
    }

    @Test
    fun `shutting down a component in a step that is cancelled`() = runTest {

        val hanging = HangingComponent()

        val (attempt, logs) = withCapturedLogs(loggerName = HangingComponent::class.java.name) { suspendCatchingFailures { stopAll { withTimeout(STEP_TIME_LIMIT) { hanging.shutdown() } } } }

        assertThat(attempt).failedThrowing<CancellationException>()
        assertThat(logs).hasMessagesContaining("Stopping")
    }

    @Test
    fun `shutting down twice at the same time`() = runTest {

        val firstFailure = IllegalStateException("Boom")
        val secondFailure = IllegalArgumentException("Bang")
        val secondFailed = CompletableDeferred<Unit>()

        val (firstAttempt, secondAttempt) = awaitAll(
            async {
                suspendCatchingFailures {
                    stopAll {
                        FailingComponent(firstFailure).shutdown()
                        secondFailed.await()
                    }
                }
            },
            async {
                suspendCatchingFailures {
                    stopAll {
                        FailingComponent(secondFailure).shutdown()
                        secondFailed.complete(Unit)
                    }
                }
            },
        )

        assertThat(firstAttempt).failedThrowing<ShutdownFailedException>().suppressedFailures().containsExactly(firstFailure)
        assertThat(secondAttempt).failedThrowing<ShutdownFailedException>().suppressedFailures().containsExactly(secondFailure)
    }

    @Test
    fun `shutting down with steps that fail after a component failed to stop`() = runTest {

        val componentFailure = IllegalStateException("Boom")
        val stepsFailure = FailureBetweenSteps(step = 2)
        val failing = FailingComponent(componentFailure)

        val attempt = suspendCatchingFailures {
            stopAll {
                failing.shutdown()
                throw stepsFailure
            }
        }

        val failure = assertThat(attempt).failedThrowing<FailureBetweenSteps>()
        failure.isSameInstanceAs(stepsFailure)
        failure.suppressedFailures().containsExactly(componentFailure)
    }

    private fun Assert<Throwable>.suppressedFailures() = transform(name = "suppressed failures") { it.suppressedExceptions }

    private class StoppingComponent : Stoppable {

        var stopped = false

        override suspend fun stop() {

            stopped = true
        }
    }

    private class FailingComponent(private val failure: Exception) : Stoppable {

        override suspend fun stop() = throw failure
    }

    private class UnfinishedComponent : Stoppable {

        override suspend fun stop() = TODO("stop the component")
    }

    // Interrupted on a thread of its own, so the interruption reaches the shutdown from another thread than the one it happened on.
    private class InterruptedElsewhereComponent : Stoppable, AutoCloseable {

        private val ownThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

        override suspend fun stop() = withContext(ownThread) { throw InterruptedException("interrupted") }

        override fun close() = ownThread.close()
    }

    // Blocks in an interruptible call, which fails at once if the shutdown's thread carries an interrupt flag.
    private class BlockingComponent : Stoppable {

        var stopped = false

        override suspend fun stop() {

            Thread.sleep(1)
            stopped = true
        }
    }

    private class AnotherFailingComponent(private val failure: Exception) : Stoppable {

        override suspend fun stop() = throw failure
    }

    private class TimingOutComponent : Stoppable {

        override suspend fun stop() = withTimeout(STEP_TIME_LIMIT) { awaitCancellation() }
    }

    private class HangingComponent : Stoppable {

        override suspend fun stop() = awaitCancellation()
    }

    /*
     * Tests run with assertions on, so kotlinx.coroutines copies an exception leaving a coroutine, to recover its stack trace, whenever it can build one from a message or a cause.
     * It can't build this one, so the test sees the very exception the steps threw.
     */
    private class FailureBetweenSteps(step: Int) : RuntimeException("step $step failed")

    // A third-party client, known to callers by its interface, whose implementation class has a name of its own.
    private interface ThirdPartyClient {

        fun close()
    }

    private class ThirdPartyClientImplementation : ThirdPartyClient {

        var closed = false

        override fun close() {

            closed = true
        }
    }

    private companion object {
        // Virtual time under runTest, so waiting this long costs nothing.
        val STEP_TIME_LIMIT = 1.seconds
    }
}
