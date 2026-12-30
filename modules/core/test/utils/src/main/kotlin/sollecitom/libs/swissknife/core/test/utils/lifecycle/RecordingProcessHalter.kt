package sollecitom.libs.swissknife.core.test.utils.lifecycle

import sollecitom.libs.swissknife.core.domain.lifecycle.ProcessHalter
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * A process halter for tests: it records each halt and never exits, so a fatal failure in a test can't stop the test JVM.
 * A test of the halt itself reads [halts]; any other test calls [assertNoHalts] once it's done, so a fatal failure nobody expected fails it, with that failure as the cause.
 */
class RecordingProcessHalter : ProcessHalter {

    private val recorded = ConcurrentLinkedQueue<Halt>()

    /** The halts so far, in the order they came. */
    val halts: List<Halt> get() = recorded.toList()

    override fun halt(reason: Throwable, circumstances: String) {

        recorded += Halt(reason, circumstances)
    }

    /** Fails, with the first recorded halt's reason as the cause, if anything halted. */
    fun assertNoHalts() {

        val first = recorded.peek() ?: return
        throw AssertionError("expected no halt, but ${recorded.size} halted, the first while ${first.circumstances}", first.reason)
    }

    /** One recorded halt: its [reason], and what the process was doing ([circumstances]). */
    data class Halt(val reason: Throwable, val circumstances: String)
}
