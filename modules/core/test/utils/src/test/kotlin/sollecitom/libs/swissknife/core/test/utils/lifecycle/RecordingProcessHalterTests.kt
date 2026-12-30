package sollecitom.libs.swissknife.core.test.utils.lifecycle

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.hasMessage
import assertk.assertions.isInstanceOf
import assertk.assertions.isSameInstanceAs
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class RecordingProcessHalterTests {

    @Test
    fun `checking for halts fails when something halted, with its reason as the cause`() {

        val halter = RecordingProcessHalter()
        val reason = NoClassDefFoundError("missing")
        halter.halt(reason, "serving GET /things")

        assertFailure { halter.assertNoHalts() }.isInstanceOf<AssertionError>().given { failure ->
            assertThat(failure).hasMessage("expected no halt, but 1 halted, the first while serving GET /things")
            assertThat(failure.cause).isSameInstanceAs(reason)
        }
    }

    @Test
    fun `checking for halts covers only the halts since the previous check`() {

        val halter = RecordingProcessHalter()
        halter.halt(NoClassDefFoundError("missing"), "serving GET /things")
        assertFailure { halter.assertNoHalts() }

        halter.assertNoHalts()
    }
}
