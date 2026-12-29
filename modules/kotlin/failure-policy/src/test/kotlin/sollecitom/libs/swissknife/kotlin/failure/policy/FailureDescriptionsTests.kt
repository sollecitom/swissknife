package sollecitom.libs.swissknife.kotlin.failure.policy

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import assertk.assertions.startsWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.util.concurrent.atomic.AtomicReference

@TestInstance(PER_CLASS)
class FailureDescriptionsTests {

    @Test
    fun `describing a failure with a message`() {

        val description = IllegalStateException("broken").description()

        assertThat(description).isEqualTo("broken")
    }

    @Test
    fun `describing a failure without a message`() {

        val description = IllegalStateException().description()

        assertThat(description).isEqualTo(IllegalStateException::class.java.name)
    }

    @Test
    fun `describing a failure with a blank message`() {

        val description = IllegalStateException(" \t").description()

        assertThat(description).isEqualTo(IllegalStateException::class.java.name)
    }

    @Test
    fun `describing a failure whose message reading is interrupted`() {

        val description = InterruptedMessage().description()
        val interruptFlagSet = Thread.interrupted()

        assertThat(description).isEqualTo(InterruptedMessage::class.java.name)
        assertThat(interruptFlagSet).isTrue()
    }

    @Test
    fun `the stack trace of a failure whose text reading is interrupted`() {

        val text = InterruptedMessage().stackTraceText()
        val interruptFlagSet = Thread.interrupted()

        assertThat(text).startsWith(InterruptedMessage::class.java.name)
        assertThat(interruptFlagSet).isTrue()
    }

    @Test
    fun `the stack trace of a failure whose frames reading is interrupted`() {

        val text = InterruptedFrames().stackTraceText()
        val interruptFlagSet = Thread.interrupted()

        assertThat(text).isEqualTo(InterruptedFrames::class.java.name)
        assertThat(interruptFlagSet).isTrue()
    }

    @Test
    fun `describing a failure whose message recurses`() {

        val description = RecursingMessage().description()

        assertThat(description).isEqualTo(RecursingMessage::class.java.name)
    }

    @Test
    fun `describing a failure whose message can't be read`() {

        val description = UnreadableMessage().description()

        assertThat(description).isEqualTo(UnreadableMessage::class.java.name)
    }

    @Test
    fun `the stack trace of an ordinary failure`() {

        val text = IllegalStateException("broken", IllegalArgumentException("cause")).stackTraceText()

        assertThat(text).startsWith("${IllegalStateException::class.java.name}: broken")
        assertThat(text).contains("Caused by: ${IllegalArgumentException::class.java.name}: cause")
    }

    @Test
    fun `the stack trace of a failure whose text recurses`() {

        val text = RecursingMessage().stackTraceText()

        assertThat(text).startsWith(RecursingMessage::class.java.name)
        assertThat(text).contains("\tat ")
    }

    // A small stack makes the chain too deep to print, whatever stack size the test JVM's threads get.
    @Test
    fun `the stack trace of a chain of causes too deep to print`() {

        val failure = (1..CHAIN_LENGTH).fold(IllegalStateException("root") as Throwable) { cause, link -> IllegalStateException("link $link", cause) }

        val text = onASmallStack { failure.stackTraceText() }

        assertThat(text).startsWith(IllegalStateException::class.java.name)
        assertThat(text).doesNotContain("Caused by")
    }

    @Test
    fun `the stack trace of a failure whose text and frames can't be read`() {

        val text = UnreadableEverything().stackTraceText()

        assertThat(text).isEqualTo(UnreadableEverything::class.java.name)
    }

    private fun onASmallStack(read: () -> String): String {

        val text = AtomicReference<String>()
        Thread(null, { text.set(read()) }, "small-stack", SMALL_STACK_SIZE).apply { start() }.join()
        return text.get()
    }

    private class RecursingMessage : RuntimeException() {

        override val message: String get() = "again: $message"
    }

    private class InterruptedMessage : RuntimeException() {

        override val message: String get() = throw InterruptedException("interrupted while reading the message")
    }

    private class UnreadableMessage : RuntimeException() {

        override val message: String get() = error("can't read the message")
    }

    // Its text can't be printed, and reading its frames is interrupted.
    private class InterruptedFrames : RuntimeException() {

        override val message: String get() = error("can't read the message")

        override fun getStackTrace(): Array<StackTraceElement> = throw InterruptedException("interrupted while reading the frames")
    }

    private class UnreadableEverything : RuntimeException() {

        override fun toString(): String = error("can't print")
        override fun getStackTrace(): Array<StackTraceElement> = error("can't read the frames")
    }

    private companion object {
        const val CHAIN_LENGTH = 10_000
        const val SMALL_STACK_SIZE = 64L * 1024
    }
}
