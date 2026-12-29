package sollecitom.libs.swissknife.kotlin.extensions.throwables

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class ThrowableCausesTests {

    @Test
    fun `the causes of a chain`() {

        val root = IllegalStateException("root")
        val middle = IllegalArgumentException("middle", root)
        val top = RuntimeException("top", middle)

        val causes = top.causes.toList()

        assertThat(causes).containsExactly(middle, root)
    }

    @Test
    fun `the causes of a circular chain`() {

        val first = CircularFailure("first")
        val second = CircularFailure("second", first)
        first.causedBy(second)

        val causes = first.causes.toList()

        assertThat(causes).containsExactly(second, first)
    }

    @Test
    fun `the causes of a chain whose failures all claim to be equal`() {

        val root = EqualToEverything("root")
        val middle = EqualToEverything("middle", root)
        val top = EqualToEverything("top", middle)

        val causes = top.causes.toList()

        assertThat(causes.map { it.message }).containsExactly("middle", "root")
    }

    @Test
    fun `the causes of a chain where a failure's cause can't be read`() {

        val unreadable = UnreadableCause("unreadable")
        val top = RuntimeException("top", unreadable)

        val causes = top.causes.toList()

        assertThat(causes.map { it.message }).containsExactly("unreadable")
    }

    @Test
    fun `the causes of a failure whose own cause can't be read`() {

        val causes = UnreadableCause("unreadable").causes.toList()

        assertThat(causes).isEmpty()
    }

    // A thrower's own cause, read through code that fails.
    private class UnreadableCause(message: String) : RuntimeException(message) {

        override val cause: Throwable get() = error("can't read the cause")
    }

    private class CircularFailure(message: String, cause: Throwable? = null) : RuntimeException(message, cause) {

        private var circularCause: Throwable? = cause

        override val cause: Throwable? get() = circularCause

        fun causedBy(cause: Throwable) {

            circularCause = cause
        }
    }

    // A thrower's own equality, which a traversal mustn't rely on.
    private class EqualToEverything(message: String, cause: Throwable? = null) : RuntimeException(message, cause) {

        override fun equals(other: Any?) = true
        override fun hashCode() = 0
        override fun toString() = "the failure '$message'"
    }
}
