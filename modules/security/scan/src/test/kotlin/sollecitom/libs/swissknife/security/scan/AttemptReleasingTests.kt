package sollecitom.libs.swissknife.security.scan

import assertk.assertions.isInstanceOf
import assertk.assertFailure
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

@TestInstance(PER_CLASS)
class AttemptReleasingTests {

    @Test
    fun `releasing after a successful attempt`() {

        var released = false
        val releaseFailures = mutableListOf<Throwable>()

        val outcome = attemptReleasing(release = { released = true }, onReleaseFailure = releaseFailures::add) { Attempt.Succeeded("report") }

        assertThat(outcome).isEqualTo(Attempt.Succeeded("report"))
        assertThat(released).isTrue()
        assertThat(releaseFailures).isEmpty()
    }

    @Test
    fun `failing to release after a successful attempt`() {

        val releaseFailure = IllegalStateException("container already gone")
        val releaseFailures = mutableListOf<Throwable>()

        val outcome = attemptReleasing(release = { throw releaseFailure }, onReleaseFailure = releaseFailures::add) { Attempt.Succeeded("report") }

        assertThat(outcome).isEqualTo(Attempt.Succeeded("report"))
        assertThat(releaseFailures).containsExactly(releaseFailure)
    }

    @Test
    fun `failing to release after a failed attempt`() {

        val attemptFailure = IllegalStateException("scan failed")
        val releaseFailure = IllegalStateException("container already gone")
        val releaseFailures = mutableListOf<Throwable>()

        val outcome = attemptReleasing(release = { throw releaseFailure }, onReleaseFailure = releaseFailures::add) { Attempt.Failed(cause = attemptFailure, output = "") }

        assertThat(outcome).isEqualTo(Attempt.Failed(cause = attemptFailure, output = ""))
        assertThat(attemptFailure.suppressed.toList()).containsExactly(releaseFailure)
        assertThat(releaseFailures).isEmpty()
    }

    @Test
    fun `releasing after an attempt that throws`() {

        var released = false

        assertFailure { attemptReleasing<String>(release = { released = true }, onReleaseFailure = {}) { throw OutOfMemoryError("no memory left") } }.isInstanceOf<OutOfMemoryError>()
        assertThat(released).isTrue()
    }

    @Test
    fun `failing to release after an attempt that throws`() {

        val attemptFailure = IllegalStateException("scan crashed")
        val releaseFailure = IllegalStateException("container already gone")

        val attempt = catchingFailures { attemptReleasing<String>(release = { throw releaseFailure }, onReleaseFailure = {}) { throw attemptFailure } }

        assertThat(attempt.exceptionOrNull()).isSameInstanceAs(attemptFailure)
        assertThat(attemptFailure.suppressed.toList()).containsExactly(releaseFailure)
    }

    @Test
    fun `failing fatally to release after an attempt that throws`() {

        val attemptFailure = IllegalStateException("scan crashed")
        val releaseFailure = OutOfMemoryError("no memory left")

        val attempt = catchingFailures { attemptReleasing<String>(release = { throw releaseFailure }, onReleaseFailure = {}) { throw attemptFailure } }

        assertThat(attempt.exceptionOrNull()).isSameInstanceAs(attemptFailure)
        assertThat(attemptFailure.suppressed.toList()).containsExactly(releaseFailure)
    }

    @Test
    fun `being interrupted while releasing after an attempt that throws`() {

        val attemptFailure = IllegalStateException("scan crashed")

        val attempt = catchingFailures { attemptReleasing<String>(release = { throw InterruptedException("interrupted") }, onReleaseFailure = {}) { throw attemptFailure } }
        val interruptFlagSet = Thread.interrupted()

        assertThat(attempt.exceptionOrNull()).isSameInstanceAs(attemptFailure)
        assertThat(interruptFlagSet).isTrue()
    }
}
