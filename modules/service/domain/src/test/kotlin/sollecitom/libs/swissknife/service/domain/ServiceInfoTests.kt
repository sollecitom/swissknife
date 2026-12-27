package sollecitom.libs.swissknife.service.domain

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import sollecitom.libs.swissknife.core.domain.identity.StringId
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.configuration.domain.Environment
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class ServiceInfoTests {

    @Nested
    @TestInstance(PER_CLASS)
    inner class Creation {

        @Test
        fun `creating service info from the environment`() {

            val environment = Environment.from("instance.node.name" to "node-1")

            val info = ServiceInfo.fromEnvironment(environment, Name("my-service"))

            assertThat(info).isEqualTo(ServiceInfo.create(StringId("node-1"), Name("my-service")))
        }

        @Test
        fun `comparing service info created alike`() {

            val created = ServiceInfo.create(StringId("instance-1"), Name("my-service"))
            val createdAlike = ServiceInfo.create(StringId("instance-1"), Name("my-service"))

            assertThat(created).isEqualTo(createdAlike)
        }

        @Test
        fun `printing service info`() {

            val info = ServiceInfo.create(StringId("instance-1"), Name("my-service"))

            val printed = info.toString()

            assertThat(printed).contains("instance-1")
            assertThat(printed).contains("my-service")
        }

        @Test
        fun `describing a service that delegates its identity`() {

            val identity = ServiceInfo.create(StringId("instance-1"), Name("my-service"))
            val service = DelegatingService(identity)

            val description = service.description

            assertThat(description).isEqualTo(identity.toString())
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class WithModuleName {

        @Test
        fun `with module name creates instance info with combined group name`() {

            val instanceId = StringId("instance-1")
            val info = ServiceInfo.create(instanceId, Name("my-service"))
            val moduleName = Name("http-api")

            val instanceInfo = info.withModuleName(moduleName)

            assertThat(instanceInfo.groupName).isEqualTo(Name("my-service.http-api"))
            assertThat(instanceInfo.nodeName).isEqualTo(Name("instance-1"))
        }

        @Test
        fun `naming a module of a service that delegates its identity`() {

            val service = DelegatingService(ServiceInfo.create(StringId("instance-1"), Name("my-service")))

            val instanceInfo = service.withModuleName(Name("http-api"))

            assertThat(instanceInfo.groupName).isEqualTo(Name("my-service.http-api"))
        }
    }

    // A service puts its identity in scope by delegation.
    private class DelegatingService(info: ServiceInfo) : ServiceInfo by info
}
