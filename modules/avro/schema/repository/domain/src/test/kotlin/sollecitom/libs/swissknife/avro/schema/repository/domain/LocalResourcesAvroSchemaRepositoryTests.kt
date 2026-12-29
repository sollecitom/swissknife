package sollecitom.libs.swissknife.avro.schema.repository.domain

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.hasMessage
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import sollecitom.libs.swissknife.core.domain.text.Name
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler
import java.util.concurrent.atomic.AtomicReference

@TestInstance(PER_CLASS)
class LocalResourcesAvroSchemaRepositoryTests {

    @Test
    fun `finding schemas in a namespace after searching another namespace`() {

        val repository = LocalResourcesAvroSchemaRepository(rootPackage = "repository")

        val _ = repository.findAllInNamespace(Name("alpha")).toList()
        val schemas = repository.findAllInNamespace(Name("beta")).map { it.resolve().fullName }.toList()

        assertThat(schemas).containsExactlyInAnyOrder("beta.Two")
    }

    @Test
    fun `a schema on the classpath is found`() {

        val repository = LocalResourcesAvroSchemaRepository(rootPackage = "repository")

        val schema = repository.getByFullyQualifiedNameOrNull(AvroSchemaName(namespace = Name("alpha"), name = Name("One")))?.resolve(emptyMap())

        assertThat(schema?.fullName).isEqualTo("alpha.One")
    }

    @Test
    fun `a schema not on the classpath isn't found`() {

        val repository = LocalResourcesAvroSchemaRepository(rootPackage = "repository")

        val locator = repository.getByFullyQualifiedNameOrNull(AvroSchemaName(namespace = Name("alpha"), name = Name("Missing")))

        assertThat(locator).isNull()
    }

    @Test
    fun `a schema on the classpath that can't be read is found, and reading it fails with its own error`() {

        val repository = LocalResourcesAvroSchemaRepository(rootPackage = "repository")
        val unreadable = AvroSchemaName(namespace = Name("alpha"), name = Name("Unreadable"))
        val locator = AtomicReference<AvroSchemaLocator?>()
        val reading = AtomicReference<Result<*>>()

        Thread {
            locator.set(repository.getByFullyQualifiedNameOrNull(unreadable))
            reading.set(catchingFailures { locator.get()?.resolve(emptyMap()) })
        }.apply { contextClassLoader = UnreadableResources(path = "repository/alpha/Unreadable.avsc") }.apply { start() }.join()

        assertThat(locator.get()).isNotNull()
        assertThat(reading.get()).failedThrowing<IOException>().hasMessage(UNREADABLE)
    }

    // Answers the one path with a location whose content can't be read, and nothing else.
    private class UnreadableResources(private val path: String) : ClassLoader(null) {

        override fun getResource(name: String): URL? = if (name == path) URL.of(URI.create("unreadable:$name"), Unreadable) else null

        private object Unreadable : URLStreamHandler() {

            override fun openConnection(url: URL): URLConnection = object : URLConnection(url) {

                override fun connect() = throw IOException(UNREADABLE)

                override fun getInputStream(): InputStream = throw IOException(UNREADABLE)
            }
        }
    }

    private companion object {
        const val UNREADABLE = "the schema can't be read"
    }
}
