package sollecitom.libs.swissknife.configuration.yaml

import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.core.exc.StreamConstraintsException
import org.http4k.format.JacksonYaml
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.error.MarkedYAMLException
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.SetTwiceInSource
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnreadableSource
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnreadableSource.Position
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnreadableSource.Reason
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.http4k.StandardEnvironment
import sollecitom.libs.swissknife.resource.utils.ResourceLoader
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path

/**
 * The settings in the YAML file at [path], read as UTF-8, to pass to [StandardEnvironment] as a source.
 * Nested keys are joined with `.`, a list's values with `,`, a `null` is the empty string and every other value its text; an empty, comment-only or `null` document holds no settings.
 * It's refused, as a [ConfigurationRefused] naming the file, when there's nothing there, when it can't be opened or read as YAML, when it's over the parser's limits, when its top level isn't a map of settings, or when two of its keys name the same setting.
 * A refusal names where the problem is, when the parser locates it, but never quotes the file, which may hold secrets.
 */
fun StandardEnvironment.fromYamlFile(path: Path): Environment = readYaml(source = path.toString()) { Files.newInputStream(path) }

/** The settings in the YAML resource [resourceName], found as [ResourceLoader] finds it, read and refused as [fromYamlFile] says, naming the resource. */
fun StandardEnvironment.fromYamlResource(resourceName: String): Environment = readYaml(source = resourceName) { ResourceLoader.openAsStream(resourceName) }

/** The settings in the YAML [input], read as UTF-8 and closed once read, and refused as [fromYamlFile] says, naming it [source]. */
fun StandardEnvironment.fromYaml(input: InputStream, source: String): Environment = readYaml(source) { input }

/** The configuration of [additionalExternalConfigFiles], read as YAML, the earlier winning, then the process's JVM properties, its environment variables and [defaultConfiguration]: [StandardEnvironment] with each file as a source. */
operator fun StandardEnvironment.invoke(additionalExternalConfigFiles: List<File>, defaultConfiguration: Environment = Environment.EMPTY): Environment = StandardEnvironment(additionalExternalConfigFiles.map { fromYamlFile(it.toPath()) }, defaultConfiguration)

private fun readYaml(source: String, open: () -> InputStream): Environment {

    val text = try {
        open().use { it.readBytes().toString(Charsets.UTF_8) }
    } catch (_: NoSuchFileException) {
        refuse(source, Reason.NOT_FOUND)
    } catch (_: FileNotFoundException) {
        // A resource named as a file URL with nothing there.
        refuse(source, Reason.NOT_FOUND)
    } catch (_: IllegalArgumentException) {
        // ResourceLoader refuses a resource that isn't on the classpath with IllegalArgumentException.
        refuse(source, Reason.NOT_FOUND)
    } catch (_: IOException) {
        refuse(source, Reason.CANNOT_OPEN)
    }
    // The whole text is counted against SnakeYAML's code-point limit before parsing, so going over it is refused as too large, where SnakeYAML would say it isn't YAML.
    // That's stricter than SnakeYAML, which counts only what it reads: only a file's first document is read, yet later documents count too, so a file whose later documents take it over is refused.
    if (text.codePointCount(0, text.length) > MAXIMUM_CODE_POINTS) refuse(source, Reason.TOO_LARGE)
    return when (val document = parse(text, source)) {
        null -> Environment.EMPTY
        is Map<*, *> -> document.settings(source)
        else -> refuse(source, Reason.NOT_A_MAP)
    }
}

// Read through http4k's own YAML mapper, as before, as whatever the document holds: a map is settings, and nothing at all (an empty, comment-only or null document) is null.
private fun parse(text: String, source: String): Any? = try {
    JacksonYaml.mapper.createParser(text).use { parser -> if (parser.nextToken() == null) null else JacksonYaml.mapper.readValue(parser, Any::class.java) }
} catch (failure: StreamConstraintsException) {
    refuse(source, Reason.TOO_LARGE, failure.position())
} catch (failure: JsonProcessingException) {
    refuse(source, Reason.NOT_YAML, failure.position())
}

// SnakeYAML's own mark says where a syntax problem is; Jackson's location is where it stopped reading, which can be the line before.
private fun JsonProcessingException.position(): Position? {

    val syntaxProblem = generateSequence<Throwable>(this) { it.cause }.take(MAXIMUM_CAUSES_WALKED).filterIsInstance<MarkedYAMLException>().firstOrNull()
    syntaxProblem?.problemMark?.let { return Position(line = it.line + 1, column = it.column + 1) }
    return location?.takeIf { it.lineNr > 0 && it.columnNr > 0 }?.let { Position(line = it.lineNr, column = it.columnNr) }
}

private fun Map<*, *>.settings(source: String): Environment {

    val settings = flattened()
    val keysBySetting = settings.map { it.first }.groupBy(::settingName)
    val setTwice = keysBySetting.values.filter { it.size > 1 }.flatMap { keys -> keys.drop(1).map { SetTwiceInSource(source = source, key = keys.first(), otherKey = it) } }
    if (setTwice.isNotEmpty()) throw ConfigurationRefused(setTwice)
    return Environment.from(*settings.toTypedArray())
}

// The name an Environment knows a key by, so two spellings of one setting are found as Environment would find them.
private fun settingName(key: String): String = Environment.from(key to "").keys().single()

private fun Map<*, *>.flattened(): List<Pair<String, String>> {

    fun convert(key: Any?, value: Any?): List<Pair<String, String>> {
        val keyString = (key ?: "").toString()

        return when (value) {
            is List<*> -> listOf(keyString to value.flatMap { convert(null, it) }.joinToString(",") { it.second })
            is Map<*, *> -> value.flattened().map { "$keyString.${it.first}" to it.second }
            else -> listOf((keyString to (value ?: "").toString()))
        }
    }

    return entries.fold(listOf()) { acc, (key, value) -> acc + convert(key, value) }
}

private fun refuse(source: String, reason: Reason, position: Position? = null): Nothing = throw ConfigurationRefused(listOf(UnreadableSource(source, reason, position)))

private const val MAXIMUM_CAUSES_WALKED = 16

// The parser's own limit: http4k's mapper builds its YAML factory with SnakeYAML's default loader options.
private val MAXIMUM_CODE_POINTS = LoaderOptions().codePointLimit
