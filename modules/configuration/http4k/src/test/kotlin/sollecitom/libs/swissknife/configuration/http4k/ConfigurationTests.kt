package sollecitom.libs.swissknife.configuration.http4k

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.containsOnly
import assertk.assertions.isEqualTo
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.net.URI
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.util.Properties
import sollecitom.libs.swissknife.configuration.domain.ConfigurationSection
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey

@TestInstance(PER_CLASS)
class ConfigurationTests {

    @Test
    fun `source precedence and typed keys work through the public environment`() {

        val first = Environment.from("service.port" to "8081")
        val second = Environment.from("service.port" to "8082")
        val env = StandardEnvironment(listOf(first, second), Environment.from("SERVICE_PORT" to "8084"), jvmProperties = Properties(), variables = mapOf("SERVICE_PORT" to "8083"))

        assertThat(EnvironmentKey.servicePort(env).value).isEqualTo(8081)
        assertThat(env["SERVICE_PORT"]).isEqualTo("8081")
    }

    @Test
    fun `a source's key and a variable's key name the same setting`() {

        val source = Environment.from("client.timeout" to "5s")
        val env = StandardEnvironment(listOf(source), Environment.EMPTY, jvmProperties = Properties(), variables = mapOf("CLIENT_TIMEOUT" to "8s"))

        assertThat(env["CLIENT_TIMEOUT"]).isEqualTo("5s")
        assertThat(env["client.timeout"]).isEqualTo("5s")
        assertThat(env.keys()).containsOnly("client-timeout")
    }

    @Test
    fun `a source listing a key it has no value for leaves the setting to the sources after it`() {

        val incomplete = object : Environment {
            override fun get(name: String): String? = null
            override fun keys() = setOf("service.port")
        }
        val env = StandardEnvironment(listOf(incomplete), Environment.EMPTY, jvmProperties = Properties(), variables = mapOf("SERVICE_PORT" to "8083"))

        assertThat(env["service.port"]).isEqualTo("8083")
    }

    @Test
    fun `attempting to read a misspelt key from a source, a JVM property and a variable under a root that refuses unknown keys`() {

        val source = Environment.from("client.timeout" to "5s", "client.timout" to "6s")
        val jvmProperties = Properties().apply { setProperty("client.tmeout", "7s") }
        val environment = StandardEnvironment(listOf(source), Environment.EMPTY, jvmProperties = jvmProperties, variables = mapOf("CLIENT_TIMEOT" to "8s"))
        val timeout = EnvironmentKey.duration().required("client.timeout")

        val attempt = catchingFailures { ConfigurationProblems().apply { addUnknownKeys(environment, root = "client", settings = setOf(timeout), unknownKeys = UnknownKeys.Refuse) }.reportAndRefuseIfAny() }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
            ConfigurationProblem.UnknownSetting(key = "client-timout", root = "client"),
            ConfigurationProblem.UnknownSetting(key = "client-tmeout", root = "client"),
            ConfigurationProblem.UnknownSetting(key = "client-timeot", root = "client"),
        )
    }

    @Test
    fun `missing defaults and invalid optional values are distinct`() {
        val defaulted = EnvironmentKey.string().defaulted("choice", "automatic")
        assertThat(defaulted(Environment.EMPTY)).isEqualTo("automatic")
        assertThat(catchingFailures { EnvironmentKey.randomSeed(Environment.from("RANDOM_SEED" to "secret")) })
            .failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(ConfigurationProblem.InvalidValue(setting = "random.seed"))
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

        val readingAttempt = catchingFailures { MyConfiguration.from(environment) }

        assertThat(readingAttempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(ConfigurationProblem.InvalidValue(setting = "service.port"))
    }

    @Test
    fun `attempting to read the configuration when a required value is missing`() {

        val environment = Environment.from(
            DatabaseConfigurationAdapter.uriKey to "postgres://postgres:123456@127.0.0.1:5432/dummy"
        )

        val readingAttempt = catchingFailures { MyConfiguration.from(environment) }

        assertThat(readingAttempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(ConfigurationProblem.MissingValue(setting = "service.port"))
    }

    @Test
    fun `reading the configuration in cascade`() {

        val servicePortValue = 8080
        val databaseURIValue = "postgres://postgres:123456@127.0.0.1:5432/dummy".let(URI::create)
        val source = Environment.from("${MyConfigurationAdapter.databaseSectionName}.${DatabaseConfigurationAdapter.uriKey}" to "$databaseURIValue")

        val defaultConfiguration = Environment.from(MyConfigurationAdapter.servicePortKey to "$servicePortValue")
        val environment = StandardEnvironment(listOf(source), defaultConfiguration, jvmProperties = Properties(), variables = emptyMap())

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