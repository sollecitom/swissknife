package sollecitom.libs.swissknife.web.api.domain.failure

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.execution.utils.onAVirtualThread

@TestInstance(PER_CLASS)
class ReasonNameTests {

    @Test
    fun `a reason name of the maximum length`() {

        val value = "a." + "b".repeat(ReasonName.MAXIMUM_LENGTH - 2)

        val name = ReasonName(value)

        assertThat(name.value).isEqualTo(value)
    }

    @Test
    fun `attempting to create a reason name longer than the maximum`() {

        val attempt = catchingFailures { ReasonName("a." + "b".repeat(ReasonName.MAXIMUM_LENGTH - 1)) }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @Test
    fun `attempting to create a reason name long enough to overflow its format's matcher is refused on a request thread`() {

        val overflowing = "a" + "-b".repeat(5_000) + ".c"

        val attempt = onAVirtualThread { catchingFailures { ReasonName(overflowing) } }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }

    @Test
    fun `attempting to create a reason name that isn't kebab-case`() {

        val attempt = catchingFailures { ReasonName("http.Request_Body") }

        assertThat(attempt).failedThrowing<IllegalArgumentException>()
    }
}
