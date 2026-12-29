package sollecitom.libs.swissknife.core.domain.lifecycle

import sollecitom.libs.swissknife.kotlin.failure.policy.description
import sollecitom.libs.swissknife.kotlin.failure.policy.rethrowingAfter
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Halts the process on a fatal failure: it starts an orderly exit, and forces the process to stop if that exit hasn't finished within [shutdownGracePeriod], which must be within [acceptedShutdownGracePeriods] so the forced stop always comes, and after the orderly exit had its chance. */
class ProcessHalter(
    private val exit: (status: Int) -> Unit = ::exitProcess,
    private val forceHalt: (status: Int) -> Unit = Runtime.getRuntime()::halt,
    private val shutdownGracePeriod: Duration = defaultShutdownGracePeriod
) {

    init {
        require(shutdownGracePeriod in acceptedShutdownGracePeriods) { "the shutdown grace period must be at least ${acceptedShutdownGracePeriods.start} and at most ${acceptedShutdownGracePeriods.endInclusive} but was $shutdownGracePeriod" }
    }

    // The deadline starts before anything else, so the forced stop comes even if logging the reason fails.
    fun halt(reason: Throwable) {

        startDeadline()
        logger.error(error = reason) { "Halting the process: ${reason.description()}" }
        thread(name = "process-halter") { exit(HALTED_STATUS) }
    }

    // A deadline that can't even start, as when the process is out of memory for a new thread, leaves no orderly exit to wait for: the process stops at once.
    private fun startDeadline() {

        rethrowingAfter(cleanUp = { forceHalt(HALTED_STATUS) }) {
            thread(name = "process-halter-deadline", isDaemon = true) {
                Thread.sleep(shutdownGracePeriod.inWholeMilliseconds)
                forceHalt(HALTED_STATUS)
            }
        }
    }

    companion object : Loggable() {
        const val HALTED_STATUS = 1

        /** How long a halted process waits for an orderly exit before it's forced to stop, unless configured otherwise. */
        val defaultShutdownGracePeriod = 30.seconds

        /**
         * The shutdown grace periods a process halter accepts, and the setting configuring one too: at least `1ms`, as a shorter period sleeps `0ms` and the forced halt races the orderly exit, and at most `Int.MAX_VALUE` milliseconds, so never for ever.
         * A copy of configuration-domain's `durationsInWholeMilliseconds`, which this module can't depend on, as configuration-domain depends on it.
         */
        val acceptedShutdownGracePeriods: ClosedRange<Duration> = 1.milliseconds..Int.MAX_VALUE.milliseconds

        // Declared after the default and the range it reads, which would otherwise still be unset.
        val system = ProcessHalter()
    }
}
