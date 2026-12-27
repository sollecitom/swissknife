package sollecitom.libs.swissknife.configuration.http4k

import assertk.assertThat
import assertk.assertions.hasMessage
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.api.io.TempDir
import java.net.URI
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.ConfigurationSection
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import java.nio.file.Files
import java.nio.file.Path

@TestInstance(PER_CLASS)
class ConfigurationTests {

    @Test
    fun `file precedence and typed keys work through the public environment`(@TempDir directory: Path) {
        val first = Files.writeString(directory.resolve("one.yml"), "service:\n  port: 8081\n")
        val second = Files.writeString(directory.resolve("two.yml"), "service:\n  port: 8082\n")
        val env = StandardEnvironment(listOf(first.toFile(), second.toFile()), Environment.from("SERVICE_PORT" to "8083"))
        assertThat(EnvironmentKey.servicePort(env).value).isEqualTo(8081)
        assertThat(env["SERVICE_PORT"]).isEqualTo("8081")
    }

    @Test
    fun `a misspelt key under a configured root is refused through the public environment`(@TempDir directory: Path) {
        val file = Files.writeString(directory.resolve("client.yml"), "client:\n  timeout: 5s\n  timout: 6s\n")
        val env = StandardEnvironment(listOf(file.toFile()))
        val timeout = EnvironmentKey.duration().required("client.timeout")
        val reading = runCatching { ConfigurationProblems().apply { addUnknownKeys(env, root = "client", settings = setOf(timeout)) }.refuseIfAny() }
        assertThat(reading).isFailure().hasMessage("'client-timout' names no setting under 'client'; the settings there are client.timeout")
    }

    @Test
    fun `missing defaults and invalid optional values are distinct`() {
        val defaulted = EnvironmentKey.string().defaulted("choice", "automatic")
        assertThat(defaulted(Environment.EMPTY)).isEqualTo("automatic")
        assertThat(runCatching { EnvironmentKey.randomSeed(Environment.from("RANDOM_SEED" to "secret")) })
            .isFailure().hasMessage("invalid configuration value for 'random.seed'")
    }

    @Test
    fun `reading the configuration when created programmatically`() {

        val databaseURIValue = "postgres://postgres:123456@127.0.0.1:5432/dummy".let(URI::create)
        val environment = Environment.from(
            MyConfigurationAdapter.servicePortKey to "8080",
            "${MyConfigurationAdapter.databaseSectionName}.${DatabaseConfigurationAdapter.uriKey}" to databaseURIValue.toString()
        )

        val configuration = MyConfiguration.from(environment)
        val databaseURI = configuration.database.uri

        assertThat(databaseURI).isEqualTo(databaseURIValue)
    }

    @Test
    fun `attempting to read the configuration when a value is invalid`() {

        val servicePortInvalidValue = "hello"
        val environment = Environment.from(
            MyConfigurationAdapter.servicePortKey to servicePortInvalidValue,
            DatabaseConfigurationAdapter.uriKey to "postgres://postgres:123456@127.0.0.1:5432/dummy"
        )

        val readingAttempt = runCatching { MyConfiguration.from(environment) }

        assertThat(readingAttempt).isFailure().isInstanceOf<IllegalArgumentException>().hasMessage("invalid configuration value for 'service.port'")
    }

    @Test
    fun `attempting to read the configuration when a required value is missing`() {

        val environment = Environment.from(
            DatabaseConfigurationAdapter.uriKey to "postgres://postgres:123456@127.0.0.1:5432/dummy"
        )

        val readingAttempt = runCatching { MyConfiguration.from(environment) }

        assertThat(readingAttempt).isFailure().isInstanceOf<IllegalArgumentException>().hasMessage("missing configuration value for 'service.port'")
    }

    @Test
    fun `reading the configuration in cascade`(@TempDir configurationDirectory: Path) {

        val configurationFilePath = configurationDirectory.resolve("application.yml")

        val servicePortValue = 8080
        val databaseURIValue = "postgres://postgres:123456@127.0.0.1:5432/dummy".let(URI::create)
        Files.write(
            configurationFilePath, listOf(
                """
            database:
              uri: $databaseURIValue
        """.trimIndent()
            )
        )

        val defaultConfiguration = Environment.from(MyConfigurationAdapter.servicePortKey to "$servicePortValue")
        val environment = StandardEnvironment(listOf(configurationFilePath.toFile()), defaultConfiguration)

        val configuration = MyConfiguration.from(environment)
        val servicePort = configuration.servicePort
        val databaseURI = configuration.database.uri

        assertThat(servicePort).isEqualTo(servicePortValue)
        assertThat(databaseURI).isEqualTo(databaseURIValue)
    }
}

private interface MyConfiguration {

    val servicePort: Int
    val database: DatabaseConfiguration

    companion object
}

private interface DatabaseConfiguration {

    val uri: URI

    companion object
}

private class MyConfigurationAdapter(private val environment: Environment, private val rootPath: String? = null) : ConfigurationSection(rootPath), MyConfiguration {

    private val servicePortProperty = EnvironmentKey.servicePort

    override val servicePort: Int = servicePortProperty(environment).value
    override val database: DatabaseConfiguration = DatabaseConfiguration.from(environment, fullPath(databaseSectionName))

    companion object {
        val servicePortKey = EnvironmentKey.servicePort.name
        val database get() = DatabaseConfigurationAdapter
        const val databaseSectionName = "database"
    }
}

private fun MyConfiguration.Companion.from(environment: Environment, rootPath: String? = null): MyConfiguration = MyConfigurationAdapter(environment, rootPath)
private fun DatabaseConfiguration.Companion.from(environment: Environment, rootPath: String? = null): DatabaseConfiguration = DatabaseConfigurationAdapter(environment, rootPath)

private class DatabaseConfigurationAdapter(private val environment: Environment, private val rootPath: String? = null) : ConfigurationSection(rootPath), DatabaseConfiguration {

    private val uriProperty = EnvironmentKey.javaURI().required(fullPath(uriKey))

    override val uri: URI = uriProperty(environment)

    companion object {
        const val uriKey = "uri"
    }
}