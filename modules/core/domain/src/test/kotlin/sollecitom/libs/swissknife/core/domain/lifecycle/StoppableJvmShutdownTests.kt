package sollecitom.libs.swissknife.core.domain.lifecycle

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.seconds

/* A JVM runs its shutdown hooks only as it exits, so the hook is exercised in a process of its own, whose error output the test reads. */
@TestInstance(PER_CLASS)
class StoppableJvmShutdownTests {

    @Test
    fun `exiting a JVM whose component, registered to stop on JVM shutdown, fails to stop`() {

        val process = ComponentFailingToStopOnJvmShutdown::class.startedInJavaProcess()

        val exited = process.waitFor(EXIT_TIME_LIMIT.inWholeMilliseconds, MILLISECONDS)

        val errorOutput = process.errorStream.bufferedReader().readText()
        assertThat(exited).isTrue()
        assertThat(errorOutput).contains(FailingToStopComponent::class.java.name)
        assertThat(errorOutput).contains("Failed to stop")
        assertThat(errorOutput).contains(FAILURE_MESSAGE)
        assertThat(errorOutput).doesNotContain(UNCAUGHT_EXCEPTION_REPORT)
    }

    // Standard output, holding the informational lines, is discarded so it can't fill up and block the process.
    private fun KClass<*>.startedInJavaProcess(): Process = ProcessBuilder(javaExecutable(), "-cp", System.getProperty("java.class.path"), java.name).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()

    private fun javaExecutable() = ProcessHandle.current().info().command().orElseThrow()

    private companion object {
        val EXIT_TIME_LIMIT = 30.seconds
        // How the JVM reports an exception escaping a thread, such as a shutdown hook.
        const val UNCAUGHT_EXCEPTION_REPORT = "Exception in thread"
    }
}

/** The process [StoppableJvmShutdownTests] runs: it registers a component that fails to stop on JVM shutdown, then exits. */
internal object ComponentFailingToStopOnJvmShutdown {

    @JvmStatic
    fun main(arguments: Array<String>) {

        FailingToStopComponent().stopOnJvmShutdown()
    }
}

private class FailingToStopComponent : Stoppable {

    override suspend fun stop() = throw IllegalStateException(FAILURE_MESSAGE)
}

private const val FAILURE_MESSAGE = "the component could not release its resources"
