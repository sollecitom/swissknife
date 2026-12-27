package sollecitom.libs.swissknife.configuration.domain

/** The problems found while reading a group of settings, refused together so each is named at once instead of one per start. */
class ConfigurationProblems {

    private val messages = mutableListOf<String>()

    /** Records a problem, worded as a sentence naming the setting it's about. */
    fun add(message: String) {
        messages += message
    }

    /** What [read] gives, or nothing if it refuses a value, recording why. */
    fun <VALUE> collecting(read: () -> VALUE): VALUE? = try {
        read()
    } catch (error: IllegalArgumentException) {
        add(error.message.orEmpty())
        null
    }

    /**
     * Records a problem for each key [environment] sets under [root] that names none of [settings] and sits under none of [nestedRoots], whose own readers judge the keys under them.
     * A misspelt key is then refused instead of silently leaving its setting at the default.
     */
    fun addUnknownKeys(environment: Environment, root: String, settings: Set<Key<*>>, nestedRoots: Set<String> = emptySet()) {

        val prefix = "${root.normalisedConfigurationName()}-"
        val known = settings.map { it.name.normalisedConfigurationName() }.toSet()
        val nestedPrefixes = nestedRoots.map { "${it.normalisedConfigurationName()}-" }
        val unknown = environment.keys().map { it.normalisedConfigurationName() }.filter { it.startsWith(prefix) && it !in known && nestedPrefixes.none(it::startsWith) }
        val accepted = (settings.map { it.name } + nestedRoots.map { "$it.<name>" }).sorted().joinToString()
        unknown.sorted().forEach { key -> add("'$key' names no setting under '$root'; the settings there are $accepted") }
    }

    /** Refuses with every problem recorded, if there's any. */
    fun refuseIfAny() = require(messages.isEmpty()) { messages.joinToString(separator = "; ") }

    companion object
}
