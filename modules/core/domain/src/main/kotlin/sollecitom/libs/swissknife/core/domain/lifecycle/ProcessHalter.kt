package sollecitom.libs.swissknife.core.domain.lifecycle

import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Halts the process on a fatal failure: it starts an orderly exit, and forces the process to stop if that exit hasn't finished within [shutdownGracePeriod], which must be positive and finite so the forced stop always comes. */
class ProcessHalter(
    private val exit: (status: Int) -> Unit = ::exitProcess,
    private val forceHalt: (status: Int) -> Unit = Runtime.getRuntime()::halt,
    private val shutdownGracePeriod: Duration = defaultShutdownGracePeriod
) {

    init {
        require(shutdownGracePeriod.isPositive() && shutdownGracePeriod.isFinite()) { "the shutdown grace period must be positive and finite but was $shutdownGracePeriod" }
    }

    fun halt(reason: Throwable) {

        logger.error(error = reason) { "Halting the process: ${reason.message}" }
        thread(name = "process-halter-deadline", isDaemon = true) {
            Thread.sleep(shutdownGracePeriod.inWholeMilliseconds)
            forceHalt(HALTED_STATUS)
        }
        thread(name = "process-halter") { exit(HALTED_STATUS) }
    }

    companion object : Loggable() {
        const val HALTED_STATUS = 1

        /** How long a halted process waits for an orderly exit before it's forced to stop, unless configured otherwise. */
        val defaultShutdownGracePeriod = 30.seconds

        // Declared after the default it reads, which would otherwise still be zero.
        val system = ProcessHalter()
    }
}
