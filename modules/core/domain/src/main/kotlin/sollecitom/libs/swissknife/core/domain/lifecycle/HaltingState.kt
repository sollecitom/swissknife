package sollecitom.libs.swissknife.core.domain.lifecycle

import sollecitom.libs.swissknife.kotlin.failure.policy.fatalFailure
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Whether a process is halting, and the record of the fatal failures that came after the first halt, shared by every halter built on it, so the first halt among them wins.
 * A process has one, [process], which `fromEnvironment` and [ProcessHalter.system] use. A test builds a fresh one for the halters it builds, so one test's halt never turns another's into “already halting”.
 */
class HaltingState {

    private val halting = AtomicBoolean(false)
    private val loggedClasses: MutableSet<Class<out Throwable>> = ConcurrentHashMap.newKeySet()
    private val counted = AtomicLong(0)
    private val countLogged = AtomicLong(0)

    // True for the one call that starts the halt; it allocates nothing, so it works when the process is out of memory.
    internal fun claimTheHalt(): Boolean = halting.compareAndSet(false, true)

    // The first halt's failure is logged in full, so a later failure of its class is counted.
    internal fun recordTheHalt(reason: Throwable) {

        val _ = loggedClasses.add(reason.loggedClass())
    }

    internal fun recordLater(reason: Throwable): LaterFailure = when {
        loggedClasses.add(reason.loggedClass()) -> LaterFailure.FirstOfItsClass
        else -> counted.incrementAndGet().let { count -> LaterFailure.Counted(count, isReportable = count.isPowerOfTen() && count.isNewlyLogged()) }
    }

    // The count of later failures not logged yet, if any, marking it logged.
    internal fun countNotYetLogged(): Long? = counted.get().takeIf { count -> count.isNewlyLogged() }

    // A wrapper carrying a fatal failure is recorded under the class of the failure it carries, so repeats of the real cause are counted together.
    private fun Throwable.loggedClass(): Class<out Throwable> = (fatalFailure ?: this).javaClass

    private fun Long.isNewlyLogged(): Boolean {

        while (true) {
            val logged = countLogged.get()
            if (this <= logged) return false
            if (countLogged.compareAndSet(logged, this)) return true
        }
    }

    private fun Long.isPowerOfTen(): Boolean {

        var remaining = this
        while (remaining >= 10 && remaining % 10 == 0L) remaining /= 10
        return remaining == 1L && this >= 10
    }

    internal sealed interface LaterFailure {

        /** The first later failure of its class, logged in full. */
        data object FirstOfItsClass : LaterFailure

        /** Another later failure of a class already logged, counted; [isReportable] when the count is to be logged now. */
        data class Counted(val count: Long, val isReportable: Boolean) : LaterFailure
    }

    companion object {

        /** The process's own halting state. Nothing in a test JVM may change it or halt through it; a test only checks, by identity, which halters use it. */
        val process = HaltingState()
    }
}
