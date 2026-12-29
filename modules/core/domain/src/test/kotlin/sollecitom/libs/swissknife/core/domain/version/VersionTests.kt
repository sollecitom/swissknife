package sollecitom.libs.swissknife.core.domain.version

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sollecitom.libs.swissknife.core.domain.text.Name

@TestInstance(PER_CLASS)
class VersionTests {

    @Test
    fun `semantic versions compare their parts numerically`() {

        assertThat<Version>(Version.Semantic(10, 0, 0)).isGreaterThan(Version.Semantic(9, 0, 0))
        assertThat<Version>(Version.Semantic(1, 10, 0)).isGreaterThan(Version.Semantic(1, 9, 0))
        assertThat<Version>(Version.Semantic(1, 0, 10)).isGreaterThan(Version.Semantic(1, 0, 9))
    }

    @Test
    fun `a semantic version is parsed as one`() {

        val version = Version.parse(Name("1.2.3"))

        assertThat(version).isEqualTo(Version.Semantic(1, 2, 3))
    }

    @ParameterizedTest
    @ValueSource(strings = ["1", "1.x", "1.2.3.4", "-1.2.3", "release"])
    fun `a version that isn't semantic is parsed as a simple one`(rawValue: String) {

        val version = Version.parse(Name(rawValue))

        assertThat(version).isEqualTo(Version.Simple(Name(rawValue)))
    }
}
