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

    /** Refuses with every problem recorded, if there's any. */
    fun refuseIfAny() = require(messages.isEmpty()) { messages.joinToString(separator = "; ") }

    companion object
}
