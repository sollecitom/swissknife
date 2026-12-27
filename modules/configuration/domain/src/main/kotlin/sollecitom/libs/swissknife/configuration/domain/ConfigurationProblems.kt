package sollecitom.libs.swissknife.configuration.domain

import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.UnknownSetting
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import kotlin.time.Duration

/**
 * The problems found while reading a group of settings, so each is named at once instead of one per start.
 * Reading ends with [reportAndRefuseIfAny], which logs the problems only reported and refuses the rest.
 */
class ConfigurationProblems {

    private val refused = mutableListOf<ConfigurationProblem>()
    private val reported = mutableListOf<ConfigurationProblem>()

    /** Records a problem that refuses the configuration. */
    fun add(problem: ConfigurationProblem) {
        refused += problem
    }

    /** What [read] gives, or nothing if it refuses the configuration, recording why. */
    fun <VALUE> collecting(read: () -> VALUE): VALUE? = try {
        read()
    } catch (refusal: ConfigurationRefused) {
        refused += refusal.problems
        null
    }

    /** The value [key] has in [environment], or nothing if it has none it can read or the value falls outside [accepted], recording why. */
    fun <VALUE : Comparable<VALUE>> within(key: Key<VALUE>, environment: Environment, accepted: ClosedRange<VALUE>): VALUE? = collecting { key(environment) }?.let { value ->
        when (value) {
            in accepted -> value
            else -> null.also { add(OutOfRange(setting = key.name, value = value.toString(), accepts = "at least ${accepted.start} and at most ${accepted.endInclusive}")) }
        }
    }

    /** The duration [key] has in [environment], or nothing if it has none it can read or it isn't positive, recording why. */
    fun positive(key: Key<Duration>, environment: Environment): Duration? = collecting { key(environment) }?.let { value ->
        when {
            value.isPositive() -> value
            else -> null.also { add(OutOfRange(setting = key.name, value = value.toString(), accepts = "positive")) }
        }
    }

    /**
     * Records each key [environment] sets under [root] that names none of [settings] and sits under none of [nestedRoots], whose own readers judge the keys under them, treating it as [unknownKeys] says.
     * A key is matched however it's spelt, so `PULSAR_OPERATION_TIMOUT` is the misspelt `pulsar.operation.timeout`.
     */
    fun addUnknownKeys(environment: Environment, root: String, settings: Set<Key<*>>, unknownKeys: UnknownKeys, nestedRoots: Set<String> = emptySet()) {

        val prefix = "${root.normalisedConfigurationName()}-"
        val known = settings.map { it.name.normalisedConfigurationName() }.toSet()
        val nestedPrefixes = nestedRoots.map { "${it.normalisedConfigurationName()}-" }
        val unknown = environment.keys().map { it.normalisedConfigurationName() }.filter { it.startsWith(prefix) && it !in known && nestedPrefixes.none(it::startsWith) }
        val problems = unknown.sorted().map { UnknownSetting(key = it, root = root) }
        when (unknownKeys) {
            UnknownKeys.Refuse -> refused += problems
            UnknownKeys.Report -> reported += problems
        }
    }

    /**
     * The properties under [root], keyed by the matching name in [knownNames], such as a library's own setting names; refuses each key under [root] that matches none of them.
     * A key matches a name however it's spelt (`root.operationTimeoutMs`, `ROOT_OPERATION_TIMEOUT_MS`, …).
     */
    fun propertiesUnderRoot(environment: Environment, root: String, knownNames: Set<String>): Map<String, String> {

        val namesByNormalisedForm = knownNames.groupBy { it.normalisedPropertyName() }
        namesByNormalisedForm.filterValues { it.size > 1 }.values.firstOrNull()?.let { colliding -> throw IllegalArgumentException("known property names $colliding can't be told apart once normalised") }
        val prefix = "${root.normalisedConfigurationName()}-"
        val keysUnderRoot = environment.keys().filter { it.normalisedConfigurationName().startsWith(prefix) }
        val (knownKeys, unknownKeys) = keysUnderRoot.partition { it.normalisedConfigurationName().removePrefix(prefix).normalisedPropertyName() in namesByNormalisedForm }
        unknownKeys.sorted().forEach { add(UnknownSetting(key = it.normalisedConfigurationName(), root = root)) }
        return knownKeys.associate { key -> namesByNormalisedForm.getValue(key.normalisedConfigurationName().removePrefix(prefix).normalisedPropertyName()).single() to environment[key]!! }
    }

    /** Logs one warning naming every problem only reported, then refuses with every other problem recorded, if there's any. */
    fun reportAndRefuseIfAny() {

        if (reported.isNotEmpty()) {
            logger.warn { "ignoring configuration keys that name no setting: ${reported.joinToString(separator = "; ")}" }
        }
        if (refused.isNotEmpty()) {
            throw ConfigurationRefused(refused.toList())
        }
    }

    companion object : Loggable()
}

private fun String.normalisedPropertyName() = lowercase().filter(Char::isLetterOrDigit)
