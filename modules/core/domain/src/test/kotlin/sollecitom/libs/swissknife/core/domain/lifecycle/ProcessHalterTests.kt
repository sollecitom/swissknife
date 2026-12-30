package sollecitom.libs.swissknife.core.domain.lifecycle

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEqualTo
import assertk.assertions.isSameInstanceAs
import assertk.assertions.prop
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
import java.util.concurrent.CompletionException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicInteger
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

        val attempt = catchingFailures { ProcessHalter.standard(state = HaltingState(), exit = {}, forceHalt = {}, shutdownGracePeriod = shutdownGracePeriod.value) }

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
        val halter = ProcessHalter.standard(state = HaltingState(), exit = { exitStatus.complete(it) }, forceHalt = {}, shutdownGracePeriod = 1.minutes)

        halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES)

        assertThat(exitStatus.get(5, SECONDS)).isEqualTo(1)
    }

    @Test
    fun `halting for a reason whose message can't be read`() {

        val exitStatus = CompletableFuture<Int>()
        val halter = ProcessHalter.standard(state = HaltingState(), exit = { exitStatus.complete(it) }, forceHalt = {}, shutdownGracePeriod = 1.minutes)

        halter.halt(UnreadableMessage(), CIRCUMSTANCES)

        assertThat(exitStatus.get(5, SECONDS)).isEqualTo(1)
    }

    @Test
    fun `halting exits from a thread other than the caller's`() {

        val exitingThread = CompletableFuture<Thread>()
        val halter = ProcessHalter.standard(state = HaltingState(), exit = { exitingThread.complete(Thread.currentThread()) }, forceHalt = {}, shutdownGracePeriod = 1.minutes)

        halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES)

        assertThat(exitingThread.get(5, SECONDS)).isNotEqualTo(Thread.currentThread())
    }

    @Test
    fun `halting forces termination when the orderly exit doesn't complete within the grace period`() {

        val forcedStatus = CompletableFuture<Int>()
        val hungShutdown = CountDownLatch(1)
        val halter = ProcessHalter.standard(state = HaltingState(), exit = { hungShutdown.await() }, forceHalt = { forcedStatus.complete(it) }, shutdownGracePeriod = 50.milliseconds)

        halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES)
        val status = forcedStatus.get(5, SECONDS)
        hungShutdown.countDown()

        assertThat(status).isEqualTo(1)
    }

    @Test
    fun `halting doesn't force termination before the grace period elapses`() {

        val forced = CompletableFuture<Int>()
        val exited = CompletableFuture<Int>()
        val halter = ProcessHalter.standard(state = HaltingState(), exit = { exited.complete(it) }, forceHalt = { forced.complete(it) }, shutdownGracePeriod = 1.minutes)

        halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES)
        exited.get(5, SECONDS)

        assertThat(forced.isDone).isFalse()
    }

    @Test
    fun `halting when logging the reason fails`() {

        val exitStatus = CompletableFuture<Int>()
        val forcedStatus = CompletableFuture<Int>()
        val halter = halter(exit = { exitStatus.complete(it) }, forceHalt = { forcedStatus.complete(it) }, shutdownGracePeriod = 1.milliseconds, log = FailingHaltLog)

        val attempt = catchingFailures { halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES) }

        assertThat(attempt).failedThrowing<IllegalStateException>()
        assertThat(exitStatus.get(5, SECONDS)).isEqualTo(1)
        assertThat(forcedStatus.get(5, SECONDS)).isEqualTo(1)
    }

    @Test
    fun `the deadline starts before the reason is logged`() {

        val steps = ConcurrentLinkedQueue<String>()
        val halter = halter(log = RecordingHaltLog(steps), startThread = { name, _, _ -> steps.add(name) })

        halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES)

        assertThat(steps.toList()).containsExactly(ProcessHalter.DEADLINE_THREAD_NAME, "halting while $CIRCUMSTANCES", ProcessHalter.EXIT_THREAD_NAME)
    }

    @Test
    fun `halting when the deadline thread can't start`() {

        var forcedStatus: Int? = null
        val halter = halter(forceHalt = { forcedStatus = it }, startThread = { _, _, _ -> throw OutOfMemoryError("unable to create native thread") })

        assertFailure { halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES) }.isInstanceOf<OutOfMemoryError>()
        assertThat(forcedStatus).isEqualTo(1)
    }

    @Test
    fun `an interrupted deadline still forces the halt`() {

        val deadline = CompletableFuture<Thread>()
        val forcedStatus = CompletableFuture<Int>()
        val halter = halter(forceHalt = { forcedStatus.complete(it) }, startThread = { name, isDaemon, body -> platformThread(name, isDaemon, body).also { if (name == ProcessHalter.DEADLINE_THREAD_NAME) deadline.complete(it) } })

        halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES)
        deadline.get(5, SECONDS).interrupt()

        assertThat(forcedStatus.get(5, SECONDS)).isEqualTo(1)
    }

    // Interrupting the sleep clears the deadline thread's interrupted flag, so only the bounded wait keeps a blocked log from holding the halt for the rest of the grace period.
    @Test
    fun `an interrupted deadline forces the halt soon even when logging the last count blocks for good`() {

        val deadline = CompletableFuture<Thread>()
        val forcedStatus = CompletableFuture<Int>()
        val loggingBlocked = CountDownLatch(1)
        val halter = halter(forceHalt = { forcedStatus.complete(it) }, shutdownGracePeriod = 1.minutes, log = BlockingCountHaltLog(loggingBlocked), startThread = { name, isDaemon, body -> platformThread(name, isDaemon, body).also { if (name == ProcessHalter.DEADLINE_THREAD_NAME) deadline.complete(it) } })

        halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES)
        repeat(2) { halter.halt(NoClassDefFoundError("missing"), "serving GET /again") }
        deadline.get(5, SECONDS).interrupt()
        val status = forcedStatus.get(5, SECONDS)
        loggingBlocked.countDown()

        assertThat(status).isEqualTo(1)
    }

    @Test
    fun `a halt during a shutdown starts the deadline and returns`() {

        val shutdownInProgress = CountDownLatch(1)
        val startedThreads = ConcurrentLinkedQueue<String>()
        val halter = halter(exit = { shutdownInProgress.await() }, startThread = { name, isDaemon, body -> startedThreads.add(name).also { platformThread(name, isDaemon, body) } })

        halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES)
        shutdownInProgress.countDown()

        assertThat(startedThreads.toList()).containsExactly(ProcessHalter.DEADLINE_THREAD_NAME, ProcessHalter.EXIT_THREAD_NAME)
    }

    @Test
    fun `fatal failures at once give one halt`() {

        val exits = AtomicInteger(0)
        val deadlines = AtomicInteger(0)
        val halter = halter(exit = { exits.incrementAndGet() }, startThread = { name, _, body -> if (name == ProcessHalter.DEADLINE_THREAD_NAME) deadlines.incrementAndGet() else body() })
        val start = CountDownLatch(1)

        val callers = (1..16).map { platformThread("caller-$it", isDaemon = false) { start.await(); halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES) } }
        start.countDown()
        callers.forEach { it.join(5_000) }

        assertThat(exits.get()).isEqualTo(1)
        assertThat(deadlines.get()).isEqualTo(1)
    }

    @Test
    fun `later fatal failures are logged in full once per class, and the rest counted at each power of ten`() {

        val lines = ConcurrentLinkedQueue<String>()
        val halter = halter(log = RecordingHaltLog(lines), startThread = { _, _, _ -> })

        halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES)
        halter.halt(NoClassDefFoundError("missing"), "serving GET /first")
        halter.halt(StackOverflowError("too deep"), "serving GET /second")
        halter.halt(CompletionException(StackOverflowError("too deep")), "serving GET /wrapped")
        halter.halt(IllegalStateException("Corrupted data"), "serving GET /like-the-first")
        repeat(8) { halter.halt(NoClassDefFoundError("missing"), "serving GET /again") }
        repeat(5) { halter.halt(StackOverflowError("too deep"), "serving GET /again") }

        assertThat(lines.toList()).containsExactly(
            "halting while $CIRCUMSTANCES",
            "already halting: NoClassDefFoundError while serving GET /first",
            "already halting: StackOverflowError while serving GET /second",
            "already halting: 10 more",
        )
    }

    @Test
    fun `the count of later fatal failures not logged yet is logged just before the forced halt`() {

        val lines = ConcurrentLinkedQueue<String>()
        val deadline = CompletableFuture<() -> Unit>()
        val halter = halter(forceHalt = { lines.add("forced") }, shutdownGracePeriod = 1.milliseconds, log = RecordingHaltLog(lines), startThread = { name, _, body ->
            when (name) {
                ProcessHalter.DEADLINE_THREAD_NAME -> deadline.complete(body)
                ProcessHalter.FINAL_COUNT_THREAD_NAME -> body()
            }
        })

        halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES)
        repeat(4) { halter.halt(NoClassDefFoundError("missing"), "serving GET /again") }
        deadline.get(5, SECONDS).invoke()

        assertThat(lines.toList()).containsExactly(
            "halting while $CIRCUMSTANCES",
            "already halting: NoClassDefFoundError while serving GET /again",
            "already halting: 3 more",
            "forced",
        )
    }

    @Test
    fun `the deadline forces the halt even when logging the last count blocks for good`() {

        val forced = CompletableFuture<Int>()
        val loggingBlocked = CountDownLatch(1)
        val halter = halter(forceHalt = { forced.complete(it) }, shutdownGracePeriod = 1.milliseconds, log = BlockingCountHaltLog(loggingBlocked), startThread = ::platformThreadIgnoringItsHandle)

        halter.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES)
        repeat(2) { halter.halt(NoClassDefFoundError("missing"), "serving GET /again") }
        val status = forced.get(5, SECONDS)
        loggingBlocked.countDown()

        assertThat(status).isEqualTo(1)
    }

    @Test
    fun `halters built on one state act once between them`() {

        val exits = AtomicInteger(0)
        val lines = ConcurrentLinkedQueue<String>()
        val state = HaltingState()
        val first = halter(state = state, exit = { exits.incrementAndGet() }, log = RecordingHaltLog(lines), startThread = ::runningOnlyTheExit)
        val second = halter(state = state, exit = { exits.incrementAndGet() }, log = RecordingHaltLog(lines), startThread = ::runningOnlyTheExit)

        first.halt(IllegalStateException("Corrupted data"), CIRCUMSTANCES)
        second.halt(NoClassDefFoundError("missing"), "serving GET /second")

        assertThat(exits.get()).isEqualTo(1)
        assertThat(lines.toList()).containsExactly("halting while $CIRCUMSTANCES", "already halting: NoClassDefFoundError while serving GET /second")
    }

    // Allowed because it only reads which state the system halter holds: no test may change the process's halting state or halt through it.
    @Test
    fun `the system halter uses the process's halting state`() {

        assertThat(ProcessHalter.system).isInstanceOf<StandardProcessHalter>().prop(StandardProcessHalter::state).isSameInstanceAs(HaltingState.process)
    }

    // Allowed because it only reads which state the halter holds, and never halts through it: no test may change the process's halting state or halt through it. `fromEnvironment` builds a service's halter this way.
    @Test
    fun `a halter of the process uses the process's halting state`() {

        assertThat(ProcessHalter.ofTheProcess(shutdownGracePeriod = 45.seconds)).isInstanceOf<StandardProcessHalter>().prop(StandardProcessHalter::state).isSameInstanceAs(HaltingState.process)
    }

    // A halter on a fresh state, with recording exit and forceHalt by default. Its threads are real unless a test passes a starter of its own, so its deadline runs, and calls the recording forceHalt once its grace period ends, a minute by default, after the test.
    private fun halter(
        state: HaltingState = HaltingState(),
        exit: (Int) -> Unit = {},
        forceHalt: (Int) -> Unit = {},
        shutdownGracePeriod: Duration = 1.minutes,
        log: HaltLog = RecordingHaltLog(ConcurrentLinkedQueue()),
        startThread: (String, Boolean, () -> Unit) -> Unit = ::platformThreadIgnoringItsHandle
    ) = StandardProcessHalter(state, exit, forceHalt, shutdownGracePeriod, log, startThread)

    // Runs the orderly exit on the caller's thread and never starts the deadline, so a test sees every exit by the time halt returns.
    private fun runningOnlyTheExit(name: String, @Suppress("unused") isDaemon: Boolean, body: () -> Unit) {

        if (name == ProcessHalter.EXIT_THREAD_NAME) body()
    }

    private fun platformThread(name: String, isDaemon: Boolean, body: () -> Unit): Thread = thread(name = name, isDaemon = isDaemon, block = body)

    private fun platformThreadIgnoringItsHandle(name: String, isDaemon: Boolean, body: () -> Unit) {

        val _ = platformThread(name, isDaemon, body)
    }

    private class RecordingHaltLog(private val lines: ConcurrentLinkedQueue<String>) : HaltLog {

        override fun halting(reason: Throwable, circumstances: String) {
            lines.add("halting while $circumstances")
        }

        override fun alreadyHalting(reason: Throwable, circumstances: String) {
            lines.add("already halting: ${reason.javaClass.simpleName} while $circumstances")
        }

        override fun alreadyHaltingCount(count: Long) {
            lines.add("already halting: $count more")
        }
    }

    // Logs the halt and later failures at once, but blocks for good when logging the count, as a log stuck on a full stdout pipe would.
    private class BlockingCountHaltLog(private val released: CountDownLatch) : HaltLog {

        override fun halting(reason: Throwable, circumstances: String) = Unit

        override fun alreadyHalting(reason: Throwable, circumstances: String) = Unit

        override fun alreadyHaltingCount(count: Long) = released.await()
    }

    private object FailingHaltLog : HaltLog {

        override fun halting(reason: Throwable, circumstances: String) = throw IllegalStateException("the log sink is broken")

        override fun alreadyHalting(reason: Throwable, circumstances: String) = throw IllegalStateException("the log sink is broken")

        override fun alreadyHaltingCount(count: Long) = throw IllegalStateException("the log sink is broken")
    }

    private class UnreadableMessage : RuntimeException() {

        override val message: String get() = error("can't read the message")
    }

    private companion object {
        const val CIRCUMSTANCES = "processing an event"
    }
}
