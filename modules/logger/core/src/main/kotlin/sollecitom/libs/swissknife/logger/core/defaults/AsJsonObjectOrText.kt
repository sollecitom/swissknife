package sollecitom.libs.swissknife.logger.core.defaults

import org.json.JSONObject
import sollecitom.libs.swissknife.json.parsing.JsonParsing
import sollecitom.libs.swissknife.json.parsing.attemptToParse

/** This logging context value as the JSON object it holds, so a log line nests it instead of quoting it, or as its text when it holds none. Text that doesn't start with `{` is never parsed. */
fun String.asJsonObjectOrText(): Any {

    if (!trimStart().startsWith('{')) { return this }
    return when (val parsing = JSONObject.attemptToParse(this)) {
        is JsonParsing.Parsed -> parsing.value
        is JsonParsing.Malformed -> this
    }
}
