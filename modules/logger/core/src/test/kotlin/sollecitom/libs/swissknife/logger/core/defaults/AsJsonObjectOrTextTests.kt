package sollecitom.libs.swissknife.logger.core.defaults

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.prop
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class AsJsonObjectOrTextTests {

    @Test
    fun `reading a context value that holds a JSON object`() {

        val value = """{"tenant":"shop"}"""

        val read = value.asJsonObjectOrText()

        assertThat(read).isInstanceOf<JSONObject>().prop("tenant") { it.getString("tenant") }.isEqualTo("shop")
    }

    @Test
    fun `reading a context value that only lenient parsing would read as JSON`() {

        val value = "{tenant: shop}"

        val read = value.asJsonObjectOrText()

        assertThat(read).isEqualTo(value)
    }

    @Test
    fun `reading a context value of plain text`() {

        val value = "shop"

        val read = value.asJsonObjectOrText()

        assertThat(read).isEqualTo(value)
    }
}
