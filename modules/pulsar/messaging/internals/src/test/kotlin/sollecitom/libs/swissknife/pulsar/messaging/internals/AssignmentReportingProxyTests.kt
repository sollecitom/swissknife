package sollecitom.libs.swissknife.pulsar.messaging.internals

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

/* The proxy's rules, over a listener interface of the same shape as v5's, without a broker. */
@TestInstance(PER_CLASS)
class AssignmentReportingProxyTests {

    @Test
    fun `equals, hashCode and toString are answered by the proxy, by identity, without reaching the listener`() {

        val listener = RecordingListener()
        val proxy = proxyOver(listener)
        val other = proxyOver(listener)

        assertThat(proxy == proxy).isTrue()
        assertThat(proxy == other).isFalse()
        assertThat(proxy.hashCode()).isEqualTo(System.identityHashCode(proxy))
        assertThat(proxy.toString()).isEqualTo("Assignment reporting over $listener")
        assertThat(listener.calls).isEmpty()
    }

    @Test
    fun `an assignment change reaches v5's listener first, then is reported`() {

        val calls = mutableListOf<String>()
        val listener = RecordingListener(calls)
        val proxy = proxyOver(listener, changed = { calls += "reported" })

        proxy.onAssignmentChange(listOf("segment-1"), emptyList())

        assertThat(calls).containsExactly("onAssignmentChange([segment-1], [])", "reported")
    }

    @Test
    fun `a method without arguments, which a proxy is called with as null, is delegated and not reported`() {

        val listener = RecordingListener()
        var reports = 0
        val proxy = proxyOver(listener, changed = { reports++ })

        val answer = proxy.describe()

        assertThat(answer).isEqualTo("listener")
        assertThat(listener.calls).containsExactly("describe()")
        assertThat(reports).isEqualTo(0)
    }

    @Test
    fun `a listener that throws is seen as it threw, the watch is broken, and nothing is reported`() {

        val failure = IllegalStateException("v5's listener failed")
        val broken = mutableListOf<Throwable>()
        var reports = 0
        val proxy = proxyOver(ThrowingListener(failure), changed = { reports++ }, broken = { broken += it })

        assertFailure { proxy.onAssignmentChange(emptyList(), emptyList()) }.isSameInstanceAs(failure)
        assertThat(broken).containsExactly(failure)
        assertThat(reports).isEqualTo(0)
    }

    @Test
    fun `a report that throws breaks the watch, and v5's listener call still returns`() {

        val failure = IllegalStateException("the report failed")
        val broken = mutableListOf<Throwable>()
        val listener = RecordingListener()
        val proxy = proxyOver(listener, changed = { throw failure }, broken = { broken += it })

        proxy.onAssignmentChange(emptyList(), emptyList())

        assertThat(listener.calls).containsExactly("onAssignmentChange([], [])")
        assertThat(broken).containsExactly(failure)
    }

    private fun proxyOver(listener: Listener, changed: () -> Unit = {}, broken: (Throwable) -> Unit = {}): Listener {

        val reported = Listener::class.java.getDeclaredMethod("onAssignmentChange", List::class.java, List::class.java)
        return assignmentReportingProxy(Listener::class.java, reported, listener, changed, broken) as Listener
    }

    /* The shape of v5's AssignmentChangeListener, with a method that takes no arguments. */
    interface Listener {
        fun onAssignmentChange(current: List<String>, previous: List<String>)
        fun describe(): String
    }

    private class RecordingListener(val calls: MutableList<String> = mutableListOf()) : Listener {
        override fun onAssignmentChange(current: List<String>, previous: List<String>) {
            calls += "onAssignmentChange($current, $previous)"
        }

        override fun describe(): String = "listener".also { calls += "describe()" }

        override fun toString() = "RecordingListener"
    }

    private class ThrowingListener(private val failure: Throwable) : Listener {
        override fun onAssignmentChange(current: List<String>, previous: List<String>) = throw failure
        override fun describe(): String = throw failure
    }
}
