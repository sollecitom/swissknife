package sollecitom.libs.swissknife.core.domain.lifecycle

import sollecitom.libs.swissknife.kotlin.failure.policy.description
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Halts the process on a fatal failure. A process has one halter, which every processor and every HTTP server it runs is given, so the first halt wins.
 * Build one with [fromEnvironment][ProcessHalter.Companion] in a service's starter, or use [system]; a test passes an implementation of its own that records the halts, so it can never exit the test JVM.
 */
interface ProcessHalter {

    /**
     * Halts the process because of [reason], a failure that happened while the process was doing what [circumstances] describes, such as `serving GET /v1/things`.
     * It returns at once: the orderly exit and the deadline that forces the process to stop run on threads of their own.
     */
    fun halt(reason: Throwable, circumstances: String)

    companion object : Loggable() {
        const val HALTED_STATUS = 1
        internal const val DEADLINE_THREAD_NAME = "process-halter-deadline"
        internal const val EXIT_THREAD_NAME = "process-halter"
        internal const val FINAL_COUNT_THREAD_NAME = "process-halter-final-count"

        /** How long a halted process waits for an orderly exit before it's forced to stop, unless configured otherwise. */
        val defaultShutdownGracePeriod = 30.seconds

        /**
         * The shutdown grace periods a process halter accepts, and the setting configuring one too: at least `1ms`, as a shorter period sleeps `0ms` and the forced halt races the orderly exit, and at most `Int.MAX_VALUE` milliseconds, so never for ever.
         * A copy of configuration-domain's `durationsInWholeMilliseconds`, which this module can't depend on, as configuration-domain depends on it.
         */
        val acceptedShutdownGracePeriods: ClosedRange<Duration> = 1.milliseconds..Int.MAX_VALUE.milliseconds

        /**
         * The process's halter with the default shutdown grace period ([defaultShutdownGracePeriod]), not the one a service configures, which `fromEnvironment` reads.
         * It shares [HaltingState.process] with every halter `fromEnvironment` builds, so it never acts as a second, independent halter: whichever of them halts first wins, and the rest record “already halting”.
         * That holds for these only: a halter built on a fresh [HaltingState], as tests build them, is independent of it.
         * Built on first use: building it checks its grace period against [acceptedShutdownGracePeriods], which an interface's companion can't read while it's still being initialised.
         */
        val system: ProcessHalter by lazy { ofTheProcess(shutdownGracePeriod = defaultShutdownGracePeriod) }
    }
}

/**
 * The standard process halter, sharing [state] with every halter built on it: the first halt starts an orderly exit, and forces the process to stop if that exit hasn't finished within [shutdownGracePeriod], which must be within [ProcessHalter.acceptedShutdownGracePeriods] so the forced stop always comes, and after the orderly exit had its chance.
 * A service's halters use [HaltingState.process], through `fromEnvironment` or [ProcessHalter.system]; a test passes a fresh [HaltingState] and recording [exit] and [forceHalt], and never the process's state.
 */
fun ProcessHalter.Companion.standard(state: HaltingState, exit: (status: Int) -> Unit = ::exitProcess, forceHalt: (status: Int) -> Unit = Runtime.getRuntime()::halt, shutdownGracePeriod: Duration = defaultShutdownGracePeriod): ProcessHalter = StandardProcessHalter(state, exit, forceHalt, shutdownGracePeriod, log = HaltLog.standard, startThread = ::startPlatformThread)

/** A halter of the process, sharing [HaltingState.process] with [ProcessHalter.system] and every other halter this builds, exiting the JVM for real; `fromEnvironment` builds a service's halter through this. */
fun ProcessHalter.Companion.ofTheProcess(shutdownGracePeriod: Duration): ProcessHalter = standard(state = HaltingState.process, shutdownGracePeriod = shutdownGracePeriod)

/**
 * The standard process halter, built by [ProcessHalter.Companion.standard].
 * Only the first [halt] on its [state] acts. Each later one is recorded as “already halting”: the first of each failure class (the first halt's included) in full, the rest counted, with the count logged as it crosses each power of ten and, if it can be within the grace period's final [FINAL_COUNT_LOG_WAIT], just before the forced halt.
 * A shutdown already under way needs nothing special: the JVM's exit then parks the exit thread, and the JVM halts after its hooks, with the shutdown's own status, while the deadline still bounds a shutdown that gets stuck.
 */
internal class StandardProcessHalter(
    val state: HaltingState,
    private val exit: (status: Int) -> Unit,
    private val forceHalt: (status: Int) -> Unit,
    private val shutdownGracePeriod: Duration,
    private val log: HaltLog,
    private val startThread: (name: String, isDaemon: Boolean, body: () -> Unit) -> Unit
) : ProcessHalter {

    init {
        require(shutdownGracePeriod in ProcessHalter.acceptedShutdownGracePeriods) { "the shutdown grace period must be at least ${ProcessHalter.acceptedShutdownGracePeriods.start} and at most ${ProcessHalter.acceptedShutdownGracePeriods.endInclusive} but was $shutdownGracePeriod" }
    }

    // The deadline starts before anything else, and the orderly exit even if logging the reason fails, so the halt is certain.
    override fun halt(reason: Throwable, circumstances: String) {

        if (!state.claimTheHalt()) {
            recordLater(reason, circumstances)
            return
        }
        startDeadline()
        try {
            state.recordTheHalt(reason)
            log.halting(reason, circumstances)
        } finally {
            startThread(ProcessHalter.EXIT_THREAD_NAME, false) { exit(ProcessHalter.HALTED_STATUS) }
        }
    }

    private fun recordLater(reason: Throwable, circumstances: String) {

        when (val record = state.recordLater(reason)) {
            HaltingState.LaterFailure.FirstOfItsClass -> log.alreadyHalting(reason, circumstances)
            is HaltingState.LaterFailure.Counted -> if (record.isReportable) log.alreadyHaltingCount(record.count)
        }
    }

    // A deadline that can't start, as when the process is out of memory for a new thread, leaves no orderly exit to wait for: the process stops at once, through a path that allocates nothing.
    // The last count is logged within the grace period's final FINAL_COUNT_LOG_WAIT, so the forced halt comes when the period ends, not after it, and never before it unless the deadline is interrupted: an interrupted sleep clears the thread's interrupted flag, then the last count is waited for at most FINAL_COUNT_LOG_WAIT and the halt forced at once, early rather than never.
    private fun startDeadline() {

        var started = false
        try {
            startThread(ProcessHalter.DEADLINE_THREAD_NAME, true) {
                val deadline = TimeSource.Monotonic.markNow() + shutdownGracePeriod
                try {
                    try {
                        Thread.sleep((deadline - FINAL_COUNT_LOG_WAIT).timeLeft().inWholeMilliseconds)
                    } finally {
                        logTheFinalCountBefore(deadline)
                    }
                    Thread.sleep(deadline.timeLeft().inWholeMilliseconds)
                } finally {
                    forceHalt(ProcessHalter.HALTED_STATUS)
                }
            }
            started = true
        } finally {
            if (!started) forceHalt(ProcessHalter.HALTED_STATUS)
        }
    }

    // Logging can block for good (a full stdout pipe), so the last count is logged on a daemon thread of its own, waited for at most FINAL_COUNT_LOG_WAIT and never past the deadline: nothing before the forced halt can block longer than that.
    private fun logTheFinalCountBefore(deadline: TimeMark) {

        val count = state.countNotYetLogged() ?: return
        val logged = CountDownLatch(1)
        startThread(ProcessHalter.FINAL_COUNT_THREAD_NAME, true) {
            try {
                log.alreadyHaltingCount(count)
            } finally {
                logged.countDown()
            }
        }
        val _ = logged.await(minOf(FINAL_COUNT_LOG_WAIT, deadline.timeLeft()).inWholeMilliseconds, MILLISECONDS)
    }

    private fun TimeMark.timeLeft(): Duration = (-elapsedNow()).coerceAtLeast(Duration.ZERO)

    companion object {
        /** How long before the end of the grace period the last count of later failures starts to be logged, and so the longest the deadline waits for it before it forces the halt. */
        val FINAL_COUNT_LOG_WAIT = 500.milliseconds
    }
}

/** What a halter logs: the halt, the first later failure of each class in full, and the count of the rest. */
internal interface HaltLog {

    fun halting(reason: Throwable, circumstances: String)

    fun alreadyHalting(reason: Throwable, circumstances: String)

    fun alreadyHaltingCount(count: Long)

    companion object {

        val standard: HaltLog = object : HaltLog {

            override fun halting(reason: Throwable, circumstances: String) = ProcessHalter.logger.error(error = reason) { "Halting the process after a fatal failure while $circumstances: ${reason.description()}" }

            override fun alreadyHalting(reason: Throwable, circumstances: String) = ProcessHalter.logger.error(error = reason) { "Already halting; another fatal failure while $circumstances: ${reason.description()}" }

            override fun alreadyHaltingCount(count: Long) = ProcessHalter.logger.error { "Already halting; $count more fatal failures since, each of a class already logged" }
        }
    }
}

private fun startPlatformThread(name: String, isDaemon: Boolean, body: () -> Unit) {

    val _ = thread(name = name, isDaemon = isDaemon, block = body)
}
