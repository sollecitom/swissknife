package sollecitom.libs.swissknife.core.test.utils.lifecycle

import sollecitom.libs.swissknife.core.domain.lifecycle.ProcessHalter
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.time.Duration

/**
 * A process halter for tests: it records each halt and never exits, so a fatal failure in a test can't stop the test JVM.
 * A test of the halt itself reads [halts], or waits for them with [awaitHalts] when the halt comes on another thread; any other test calls [assertNoHalts] once it's done, so a fatal failure nobody expected fails it, with that failure as the cause.
 */
class RecordingProcessHalter : ProcessHalter {

    private val lock = ReentrantLock()
    private val halted = lock.newCondition()
    private val recorded = mutableListOf<Halt>()

    /** The halts since the last [assertNoHalts] (or since this was built), in the order they came. */
    val halts: List<Halt> get() = lock.withLock { recorded.toList() }

    override fun halt(reason: Throwable, circumstances: String) {

        lock.withLock {
            recorded += Halt(reason, circumstances)
            halted.signalAll()
        }
    }

    /** The halts since the last [assertNoHalts], once there are at least [count] of them, waiting at most [timeout]; fails if fewer came in time. */
    fun awaitHalts(count: Int, timeout: Duration): List<Halt> = lock.withLock {

        var remaining = timeout.inWholeNanoseconds
        while (recorded.size < count) {
            if (remaining <= 0) throw AssertionError("expected at least $count halts within $timeout, but ${recorded.size} came")
            remaining = halted.awaitNanos(remaining)
        }
        recorded.toList()
    }

    /**
     * Fails, with the first recorded halt's reason as the cause, if anything halted since the previous call, and forgets the halts it checked, so a halter shared by a test class fails only the test whose check finds the halt, not every later one.
     * A class sharing one calls it after each test, and once more after stopping what it started, for a halt that came while stopping.
     */
    fun assertNoHalts() {

        val halts = lock.withLock { recorded.toList().also { recorded.clear() } }
        val first = halts.firstOrNull() ?: return
        throw AssertionError("expected no halt, but ${halts.size} halted, the first while ${first.circumstances}", first.reason)
    }

    /** One recorded halt: its [reason], and what the process was doing ([circumstances]). */
    data class Halt(val reason: Throwable, val circumstances: String)
}
