package sollecitom.libs.swissknife.configuration.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.SetTwiceInSource
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnreadableSource
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnreadableSource.Position
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnreadableSource.Reason

@TestInstance(PER_CLASS)
class ConfigurationProblemTests {

    @Test
    fun `problems written by hand are equal when every property is, and differ when any one does`() {

        val setTwice = SetTwiceInSource(source = "a.yml", key = "a.b", otherKey = "a_b")
        val unreadable = UnreadableSource(source = "a.yml", reason = Reason.NOT_YAML, position = Position(line = 3, column = 1))

        assertThat(SetTwiceInSource(source = "a.yml", key = "a.b", otherKey = "a_b")).isEqualTo(setTwice)
        assertThat(SetTwiceInSource(source = "a.yml", key = "a.b", otherKey = "a_b").hashCode()).isEqualTo(setTwice.hashCode())
        listOf(SetTwiceInSource(source = "b.yml", key = "a.b", otherKey = "a_b"), SetTwiceInSource(source = "a.yml", key = "a.c", otherKey = "a_b"), SetTwiceInSource(source = "a.yml", key = "a.b", otherKey = "a_c")).forEach { assertThat(it).isNotEqualTo(setTwice) }

        assertThat(UnreadableSource(source = "a.yml", reason = Reason.NOT_YAML, position = Position(line = 3, column = 1))).isEqualTo(unreadable)
        assertThat(UnreadableSource(source = "a.yml", reason = Reason.NOT_YAML, position = Position(line = 3, column = 1)).hashCode()).isEqualTo(unreadable.hashCode())
        listOf(
            UnreadableSource(source = "b.yml", reason = Reason.NOT_YAML, position = Position(line = 3, column = 1)),
            UnreadableSource(source = "a.yml", reason = Reason.NOT_A_MAP, position = Position(line = 3, column = 1)),
            UnreadableSource(source = "a.yml", reason = Reason.NOT_YAML, position = Position(line = 4, column = 1)),
            UnreadableSource(source = "a.yml", reason = Reason.NOT_YAML, position = Position(line = 3, column = 2)),
            UnreadableSource(source = "a.yml", reason = Reason.NOT_YAML, position = null),
        ).forEach { assertThat(it).isNotEqualTo(unreadable) }
        assertThat(Position(line = 3, column = 1).toString()).isEqualTo("Position(line=3, column=1)")
    }
}
