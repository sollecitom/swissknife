package sollecitom.libs.swissknife.kotlin.failure.policy

import assertk.assertThat
import assertk.assertions.isSameInstanceAs
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import sollecitom.libs.swissknife.test.utils.assertions.succeededWithResult

@TestInstance(PER_CLASS)
class ExceptionsOnlyTests {

    @Test
    fun `a success`() {

        val outcome = Result.success("value").exceptionsOnly()

        assertThat(outcome).succeededWithResult("value")
    }

    @Test
    fun `a failure that is an exception`() {

        val thrown = IllegalStateException("broken")

        val outcome = Result.failure<String>(thrown).exceptionsOnly()

        assertThat(outcome).failedThrowing<IllegalStateException>().isSameInstanceAs(thrown)
    }

    @Test
    fun `a failure that is an error`() {

        val thrown = NotImplementedError("not yet")

        val attempt = runCatching { Result.failure<String>(thrown).exceptionsOnly() }

        assertThat(attempt).failedThrowing<NotImplementedError>().isSameInstanceAs(thrown)
    }
}
