package sollecitom.libs.swissknife.configuration.yaml

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import assertk.assertions.prop
import assertk.assertions.single
import org.http4k.format.JacksonYaml
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import org.junit.jupiter.api.io.TempDir
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnreadableSource
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnreadableSource.Position
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnreadableSource.Reason
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblems
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys
import sollecitom.libs.swissknife.configuration.http4k.StandardEnvironment
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

@TestInstance(PER_CLASS)
class YamlConfigurationTests {

    @Nested
    inner class AsSources {

        @Test
        fun `file precedence and typed keys work through the public environment`(@TempDir directory: Path) {

            val first = Files.writeString(directory.resolve("one.yml"), "service:\n  port: 8081\n")
            val second = Files.writeString(directory.resolve("two.yml"), "service:\n  port: 8082\n")
            val env = StandardEnvironment(listOf(first, second).map { StandardEnvironment.fromYamlFile(it) }, Environment.from("SERVICE_PORT" to "8083"), jvmProperties = Properties(), variables = emptyMap())

            assertThat(EnvironmentKey.servicePort(env).value).isEqualTo(8081)
            assertThat(env["SERVICE_PORT"]).isEqualTo("8081")
        }

        @Test
        fun `attempting to read a misspelt key from a file, a JVM property and a variable under a root that refuses unknown keys`(@TempDir directory: Path) {

            val file = Files.writeString(directory.resolve("client.yml"), "client:\n  timeout: 5s\n  timout: 6s\n")
            val jvmProperties = Properties().apply { setProperty("client.tmeout", "7s") }
            val environment = StandardEnvironment(listOf(StandardEnvironment.fromYamlFile(file)), Environment.EMPTY, jvmProperties = jvmProperties, variables = mapOf("CLIENT_TIMEOT" to "8s"))
            val timeout = EnvironmentKey.duration().required("client.timeout")

            val attempt = catchingFailures { ConfigurationProblems().apply { addUnknownKeys(environment, root = "client", settings = setOf(timeout), unknownKeys = UnknownKeys.Refuse) }.reportAndRefuseIfAny() }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactlyInAnyOrder(
                ConfigurationProblem.UnknownSetting(key = "client-timout", root = "client"),
                ConfigurationProblem.UnknownSetting(key = "client-tmeout", root = "client"),
                ConfigurationProblem.UnknownSetting(key = "client-timeot", root = "client"),
            )
        }

        @Test
        fun `reading the configuration in cascade`(@TempDir directory: Path) {

            val databaseURIValue = "postgres://postgres:123456@127.0.0.1:5432/dummy".let(URI::create)
            val file = Files.writeString(directory.resolve("application.yml"), "database:\n  uri: $databaseURIValue\n")
            val defaultConfiguration = Environment.from(EnvironmentKey.servicePort.name to "8080")

            val environment = StandardEnvironment(listOf(StandardEnvironment.fromYamlFile(file)), defaultConfiguration, jvmProperties = Properties(), variables = emptyMap())

            assertThat(EnvironmentKey.servicePort(environment).value).isEqualTo(8080)
            assertThat(EnvironmentKey.javaURI().required("database.uri")(environment)).isEqualTo(databaseURIValue)
        }

        @Test
        fun `reading files through the entry point that takes them, the earlier winning over the defaults`(@TempDir directory: Path) {

            val first = Files.writeString(directory.resolve("one.yml"), "yaml-configuration-tests:\n  first: one\n")
            val second = Files.writeString(directory.resolve("two.yml"), "yaml-configuration-tests:\n  first: two\n  second: two\n")

            val environment = StandardEnvironment(listOf(first.toFile(), second.toFile()), Environment.from("yaml-configuration-tests.third" to "default"))

            assertThat(environment["yaml-configuration-tests.first"]).isEqualTo("one")
            assertThat(environment["yaml-configuration-tests.second"]).isEqualTo("two")
            assertThat(environment["yaml-configuration-tests.third"]).isEqualTo("default")
        }

        @Test
        fun `attempting to read a malformed second file through the entry point that takes files`(@TempDir directory: Path) {

            val first = Files.writeString(directory.resolve("one.yml"), "service:\n  port: 8081\n")
            val second = Files.writeString(directory.resolve("two.yml"), "service:\n  port: [8082\n")

            val attempt = catchingFailures { StandardEnvironment(listOf(first.toFile(), second.toFile())) }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isUnreadable(source = second.toString(), reason = Reason.NOT_YAML)
        }

        @Test
        fun `reading a resource`() {

            val environment = StandardEnvironment.fromYamlResource("yaml-configuration-tests.yml")

            assertThat(environment["service.port"]).isEqualTo("8085")
        }

        @Test
        fun `reading a stream closes it`() {

            var closed = false
            val input = object : FilterInputStream(ByteArrayInputStream("service:\n  port: 8086\n".toByteArray())) {
                override fun close() {
                    closed = true
                    super.close()
                }
            }

            val environment = StandardEnvironment.fromYaml(input, source = "a stream")

            assertThat(environment["service.port"]).isEqualTo("8086")
            assertThat(closed).isTrue()
        }
    }

    @Nested
    inner class Values {

        @Test
        fun `values are read as before, nested keys joined with dots, lists with commas, null as empty, numbers and booleans as their text`() {

            val yaml = """
                server:
                  port: 8080
                  hosts: [alpha, beta]
                  nested:
                    deeper: value
                  empty: null
                  enabled: true
                  ratio: 1.50
                  exponent: 1e3
                  huge: 123456789012345678901234567890
                  words:
                    - one
                    - two
            """.trimIndent()

            val environment = StandardEnvironment.fromYaml(yaml.byteInputStream(), source = "values")

            assertThat(environment.asPairs()).isEqualTo(Environment.from(*previousReading(yaml).toTypedArray()).asPairs())
            assertThat(environment["server.ratio"]).isEqualTo("1.50")
            assertThat(environment["server.huge"]).isEqualTo("123456789012345678901234567890")
            assertThat(environment["server.hosts"]).isEqualTo("alpha,beta")
            assertThat(environment["server.empty"]).isEqualTo("")
        }

        @Test
        fun `a key given twice in one map is read as its later value, as before`() {

            val environment = StandardEnvironment.fromYaml("a: 1\na: 2\n".byteInputStream(), source = "duplicates")

            assertThat(environment["a"]).isEqualTo("2")
        }

        @Test
        fun `attempting to read two keys that name the same setting`() {

            val attempt = catchingFailures { StandardEnvironment.fromYaml("server_port: 1\nserver:\n  port: 2\n".byteInputStream(), source = "collisions") }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(ConfigurationProblem.SetTwiceInSource(source = "collisions", key = "server_port", otherKey = "server.port"))
            assertThat(attempt.exceptionOrNull()?.message).isEqualTo("'server_port' and 'server.port' in 'collisions' set the same setting: set only one of them")
        }

        @Test
        fun `attempting to read one key written twice, once nested and once with dots`() {

            val attempt = catchingFailures { StandardEnvironment.fromYaml("a.b: 1\na:\n  b: 2\n".byteInputStream(), source = "twice.yml") }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(ConfigurationProblem.SetTwiceInSource(source = "twice.yml", key = "a.b", otherKey = "a.b"))
            assertThat(attempt.exceptionOrNull()?.message).isEqualTo("'a.b' is set twice in 'twice.yml': set it once")
        }

        @Test
        fun `an empty, a comment-only, a tilde and a null document hold no settings`() {

            val documents = listOf("", "# every setting commented out\n# server:\n#   port: 8080\n", "~\n", "null\n")

            documents.forEach { document ->
                val environment = StandardEnvironment.fromYaml(document.byteInputStream(), source = "empty")
                val readingAPort = catchingFailures { EnvironmentKey.servicePort(environment) }

                assertThat(environment.keys()).isEmpty()
                assertThat(readingAPort).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).containsExactly(ConfigurationProblem.MissingValue(setting = EnvironmentKey.servicePort.name))
            }
        }
    }

    @Nested
    inner class Refusals {

        @Test
        fun `attempting to read YAML with a tab-indented line names the line the problem is on, without quoting it`() {

            val attempt = catchingFailures { StandardEnvironment.fromYaml("service:\n  port: 8080\n\tpassword: hunter2-secret\n".byteInputStream(), source = "tabs.yml") }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isEqualTo(UnreadableSource(source = "tabs.yml", reason = Reason.NOT_YAML, position = Position(line = 3, column = 1)))
            assertThat(attempt.exceptionOrNull()?.message.orEmpty()).doesNotContain("hunter2-secret")
        }

        @Test
        fun `attempting to read YAML with an unclosed list names where the list should have closed`() {

            val attempt = catchingFailures { StandardEnvironment.fromYaml("service:\n  port: 8080\n  hosts: [alpha, beta\n".byteInputStream(), source = "unclosed.yml") }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isEqualTo(UnreadableSource(source = "unclosed.yml", reason = Reason.NOT_YAML, position = Position(line = 4, column = 1)))
        }

        @Test
        fun `attempting to read YAML with a mapping value where none is allowed names its line and column`() {

            val attempt = catchingFailures { StandardEnvironment.fromYaml("service:\n  port: 8080\n  name: a: b\n".byteInputStream(), source = "mapping.yml") }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isEqualTo(UnreadableSource(source = "mapping.yml", reason = Reason.NOT_YAML, position = Position(line = 3, column = 10)))
        }

        @Test
        fun `attempting to read a document whose top level is a list or a value, without quoting the value`() {

            val list = catchingFailures { StandardEnvironment.fromYaml("- alpha\n- beta\n".byteInputStream(), source = "list.yml") }
            val value = catchingFailures { StandardEnvironment.fromYaml("s3cr3t-value\n".byteInputStream(), source = "value.yml") }

            assertThat(list).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isUnreadable(source = "list.yml", reason = Reason.NOT_A_MAP)
            assertThat(value).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isUnreadable(source = "value.yml", reason = Reason.NOT_A_MAP)
            assertThat(value.exceptionOrNull()?.message.orEmpty()).doesNotContain("s3cr3t-value")
        }

        @Test
        fun `attempting to read a missing file, a missing resource and a resource whose URL names nothing`(@TempDir directory: Path) {

            val missingFile = directory.resolve("missing.yml")
            val missingURL = directory.resolve("missing-too.yml").toUri().toString()

            val file = catchingFailures { StandardEnvironment.fromYamlFile(missingFile) }
            val resource = catchingFailures { StandardEnvironment.fromYamlResource("no-such-resource.yml") }
            val url = catchingFailures { StandardEnvironment.fromYamlResource(missingURL) }

            assertThat(file).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isEqualTo(UnreadableSource(source = missingFile.toString(), reason = Reason.NOT_FOUND))
            assertThat(resource).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isEqualTo(UnreadableSource(source = "no-such-resource.yml", reason = Reason.NOT_FOUND))
            assertThat(url).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isEqualTo(UnreadableSource(source = missingURL, reason = Reason.NOT_FOUND))
        }

        @Test
        fun `attempting to read a file that is there but can't be read, such as a directory`(@TempDir directory: Path) {

            val attempt = catchingFailures { StandardEnvironment.fromYamlFile(directory) }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isEqualTo(UnreadableSource(source = directory.toString(), reason = Reason.CANNOT_OPEN))
        }

        @Test
        fun `a file of two documents is read as its first document`() {

            val environment = StandardEnvironment.fromYaml("a: 1\n---\nb: 2\n".byteInputStream(), source = "two-documents.yml")

            assertThat(environment["a"]).isEqualTo("1")
            assertThat(environment["b"]).isEqualTo(null)
        }

        @Test
        fun `attempting to read a file of two documents whose second takes it over the parser's code-point limit`() {

            val document = "a: 1\n---\nb: ${"x".repeat(3_145_728)}\n"

            val attempt = catchingFailures { StandardEnvironment.fromYaml(document.byteInputStream(), source = "two-documents.yml") }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isEqualTo(UnreadableSource(source = "two-documents.yml", reason = Reason.TOO_LARGE))
        }

        @Test
        fun `attempting to read a document over the parser's limit of 3,145,728 code points`() {

            val document = "a: ${"x".repeat(3_145_728)}\n"

            val attempt = catchingFailures { StandardEnvironment.fromYaml(document.byteInputStream(), source = "large.yml") }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isEqualTo(UnreadableSource(source = "large.yml", reason = Reason.TOO_LARGE))
        }

        @Test
        fun `attempting to read a document nested beyond the parser's limit`() {

            val depth = 1_001
            val attempt = catchingFailures { StandardEnvironment.fromYaml("deep: ${"[".repeat(depth)}${"]".repeat(depth)}\n".byteInputStream(), source = "deep.yml") }

            assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isUnreadable(source = "deep.yml", reason = Reason.TOO_LARGE)
        }

        @Test
        fun `a refusal reads as a sentence naming the source, the place and the reason`() {

            val problem = UnreadableSource(source = "config/service.yml", reason = Reason.NOT_YAML, position = Position(line = 3, column = 1))

            assertThat(problem.toString()).isEqualTo("'config/service.yml' can't be read as configuration at line 3, column 1: it isn't valid YAML")
        }
    }
}

private fun assertk.Assert<ConfigurationProblem>.isUnreadable(source: String, reason: Reason) = given { problem ->
    assertThat(problem is UnreadableSource && problem.source == source && problem.reason == reason, "$problem is $reason, for $source").isTrue()
}

private fun Environment.asPairs(): Map<String, String?> = keys().associateWith { get(it) }

// How the YAML was read before it moved to this module, kept as the reference the values must match.
private fun previousReading(yaml: String): List<Pair<String, String>> {

    val map = JacksonYaml.asA<Map<String, Any>>(yaml)

    fun Map<*, *>.flatten(): List<Pair<String, String>> {
        fun convert(key: Any?, value: Any?): List<Pair<String, String>> {
            val keyString = (key ?: "").toString()

            return when (value) {
                is List<*> -> listOf(keyString to value.flatMap { convert(null, it) }.joinToString(",") { it.second })
                is Map<*, *> -> value.flatten().map { "$keyString.${it.first}" to it.second }
                else -> listOf((keyString to (value ?: "").toString()))
            }
        }

        return entries.fold(listOf()) { acc, (key, value) -> acc + convert(key, value) }
    }

    return map.flatten()
}
