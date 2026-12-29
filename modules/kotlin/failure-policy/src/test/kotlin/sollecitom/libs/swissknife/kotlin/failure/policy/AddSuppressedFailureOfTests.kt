package sollecitom.libs.swissknife.kotlin.failure.policy

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class AddSuppressedFailureOfTests {

    @Test
    fun `a step that succeeds`() {

        val first = IllegalStateException("first")

        first.addSuppressedFailureOf {}

        assertThat(first.suppressedExceptions).isEmpty()
    }

    @Test
    fun `a step that fails fatally`() {

        val first = IllegalStateException("first")
        val later = OutOfMemoryError("no memory left")

        first.addSuppressedFailureOf { throw later }

        assertThat(first.suppressedExceptions).containsExactly(later)
    }

    @Test
    fun `a step that throws the first failure again`() {

        val first = IllegalStateException("first")

        first.addSuppressedFailureOf { throw first }

        assertThat(first.suppressedExceptions).isEmpty()
    }

    @Test
    fun `a step that is interrupted`() {

        val first = IllegalStateException("first")
        val interruption = InterruptedException("interrupted")

        first.addSuppressedFailureOf { throw interruption }
        val interruptFlagSet = Thread.interrupted()

        assertThat(first.suppressedExceptions).containsExactly(interruption)
        assertThat(interruptFlagSet).isTrue()
    }
}
