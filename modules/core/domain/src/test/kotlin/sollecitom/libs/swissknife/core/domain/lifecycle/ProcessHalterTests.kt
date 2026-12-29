package sollecitom.libs.swissknife.core.domain.lifecycle

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.test.utils.params.TestArgument
import sollecitom.libs.swissknife.test.utils.params.parameterizedTestArguments
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class ProcessHalterTests {

    @ParameterizedTest
    @MethodSource("unacceptedShutdownGracePeriods")
    fun `attempting to create a process halter with a shutdown grace period it doesn't accept`(shutdownGracePeriod: TestArgument<Duration>) {

        val attempt = catchingFailures { ProcessHalter(exit = {}, forceHalt = {}, shutdownGracePeriod = shutdownGracePeriod.value) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    private fun unacceptedShutdownGracePeriods() = parameterizedTestArguments(
        "zero" to Duration.ZERO,
        "shorter than a millisecond" to 999.microseconds,
        "negative" to (-1).seconds,
        "longer than Int.MAX_VALUE milliseconds" to (Int.MAX_VALUE.toLong() + 1).milliseconds,
        "infinite" to Duration.INFINITE,
    )

    @Test
    fun `halting exits with a non-zero status`() {

        val exitStatus = CompletableFuture<Int>()
        val halter = ProcessHalter(exit = { exitStatus.complete(it) }, forceHalt = {}, shutdownGracePeriod = 1.minutes)

        halter.halt(IllegalStateException("Corrupted data"))

        assertThat(exitStatus.get(5, SECONDS)).isEqualTo(1)
    }

    @Test
    fun `halting for a reason whose message can't be read`() {

        val exitStatus = CompletableFuture<Int>()
        val halter = ProcessHalter(exit = { exitStatus.complete(it) }, forceHalt = {}, shutdownGracePeriod = 1.minutes)

        halter.halt(UnreadableMessage())

        assertThat(exitStatus.get(5, SECONDS)).isEqualTo(1)
    }

    @Test
    fun `halting exits from a thread other than the caller's`() {

        val exitingThread = CompletableFuture<Thread>()
        val halter = ProcessHalter(exit = { exitingThread.complete(Thread.currentThread()) }, forceHalt = {}, shutdownGracePeriod = 1.minutes)

        halter.halt(IllegalStateException("Corrupted data"))

        assertThat(exitingThread.get(5, SECONDS)).isNotEqualTo(Thread.currentThread())
    }

    @Test
    fun `halting forces termination when the orderly exit doesn't complete within the grace period`() {

        val forcedStatus = CompletableFuture<Int>()
        val hungShutdown = CountDownLatch(1)
        val halter = ProcessHalter(exit = { hungShutdown.await() }, forceHalt = { forcedStatus.complete(it) }, shutdownGracePeriod = 50.milliseconds)

        halter.halt(IllegalStateException("Corrupted data"))
        val status = forcedStatus.get(5, SECONDS)
        hungShutdown.countDown()

        assertThat(status).isEqualTo(1)
    }

    @Test
    fun `halting doesn't force termination before the grace period elapses`() {

        val forced = CompletableFuture<Int>()
        val exited = CompletableFuture<Int>()
        val halter = ProcessHalter(exit = { exited.complete(it) }, forceHalt = { forced.complete(it) }, shutdownGracePeriod = 1.minutes)

        halter.halt(IllegalStateException("Corrupted data"))
        exited.get(5, SECONDS)

        assertThat(forced.isDone).isFalse()
    }

    @Test
    fun `halting when logging the reason fails`() {

        val exitStatus = CompletableFuture<Int>()
        val forcedStatus = CompletableFuture<Int>()
        val halter = ProcessHalter(exit = { exitStatus.complete(it) }, forceHalt = { forcedStatus.complete(it) }, shutdownGracePeriod = 1.milliseconds, logHalt = { throw IllegalStateException("the log sink is broken") }, startThread = ::platformThread)

        val attempt = catchingFailures { halter.halt(IllegalStateException("Corrupted data")) }

        assertThat(attempt).failedThrowing<IllegalStateException>()
        assertThat(exitStatus.get(5, SECONDS)).isEqualTo(1)
        assertThat(forcedStatus.get(5, SECONDS)).isEqualTo(1)
    }

    @Test
    fun `the deadline starts before the reason is logged`() {

        val steps = ConcurrentLinkedQueue<String>()
        val halter = ProcessHalter(exit = {}, forceHalt = {}, shutdownGracePeriod = 1.minutes, logHalt = { steps.add("log") }, startThread = { name, _, _ -> steps.add(name) })

        halter.halt(IllegalStateException("Corrupted data"))

        assertThat(steps.toList()).containsExactly(ProcessHalter.DEADLINE_THREAD_NAME, "log", ProcessHalter.EXIT_THREAD_NAME)
    }

    @Test
    fun `halting when the deadline thread can't start`() {

        var forcedStatus: Int? = null
        val halter = ProcessHalter(exit = {}, forceHalt = { forcedStatus = it }, shutdownGracePeriod = 1.minutes, logHalt = {}, startThread = { _, _, _ -> throw OutOfMemoryError("unable to create native thread") })

        assertFailure { halter.halt(IllegalStateException("Corrupted data")) }.isInstanceOf<OutOfMemoryError>()
        assertThat(forcedStatus).isEqualTo(1)
    }

    @Test
    fun `an interrupted deadline still forces the halt`() {

        val deadline = CompletableFuture<Thread>()
        val forcedStatus = CompletableFuture<Int>()
        val halter = ProcessHalter(exit = {}, forceHalt = { forcedStatus.complete(it) }, shutdownGracePeriod = 1.minutes, logHalt = {}, startThread = { name, isDaemon, body -> platformThread(name, isDaemon, body).also { if (name == ProcessHalter.DEADLINE_THREAD_NAME) deadline.complete(it) } })

        halter.halt(IllegalStateException("Corrupted data"))
        deadline.get(5, SECONDS).interrupt()

        assertThat(forcedStatus.get(5, SECONDS)).isEqualTo(1)
    }

    private fun platformThread(name: String, isDaemon: Boolean, body: () -> Unit): Thread = thread(name = name, isDaemon = isDaemon, block = body)

    private class UnreadableMessage : RuntimeException() {

        override val message: String get() = error("can't read the message")
    }
}
