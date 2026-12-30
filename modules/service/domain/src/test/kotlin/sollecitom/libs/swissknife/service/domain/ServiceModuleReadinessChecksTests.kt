package sollecitom.libs.swissknife.service.domain

import assertk.assertThat
import assertk.assertions.isEmpty
import org.junit.jupiter.api.Test
import sollecitom.libs.swissknife.core.domain.text.Name

class ServiceModuleReadinessChecksTests {

    @Test
    fun `a module offers no readiness checks unless it says so`() {

        val module = PlainModule(name = Name("plain"))

        assertThat(module.readinessChecks).isEmpty()
    }

    private class PlainModule(override val name: Name) : ServiceModule {
        override suspend fun start() {}
        override suspend fun stop() {}
    }
}
