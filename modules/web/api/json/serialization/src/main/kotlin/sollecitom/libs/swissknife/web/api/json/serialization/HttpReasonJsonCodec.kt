package sollecitom.libs.swissknife.web.api.json.serialization

import org.json.JSONObject
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.ReasonName

/**
 * Writes and reads the facts of one declared reason: the members beside the common ones (`type`, `reason`, `status`, `effect`), named in kebab-case after the reason's properties.
 * The serde writes the common members itself, and matches a failure to its codec by [type] when writing and by [name] when reading.
 */
interface HttpReasonJsonCodec<REASON : HttpFailure.Declared> {

    val type: Class<REASON>
    val name: ReasonName

    fun writeFacts(reason: REASON, facts: JSONObject)

    /** The reason with the facts [facts] holds; throws when they don't read, and the body then reads as its code's `Unrecognised` case. */
    fun readFacts(facts: JSONObject): REASON

    companion object
}

/** The codec of a reason without facts, which always reads as [reason] itself. */
fun <REASON : HttpFailure.Declared> HttpReasonJsonCodec.Companion.withoutFacts(reason: REASON): HttpReasonJsonCodec<REASON> = FactlessReasonJsonCodec(reason)

private class FactlessReasonJsonCodec<REASON : HttpFailure.Declared>(private val reason: REASON) : HttpReasonJsonCodec<REASON> {

    @Suppress("UNCHECKED_CAST")
    override val type: Class<REASON> = reason.javaClass as Class<REASON>
    override val name get() = reason.reason

    override fun writeFacts(reason: REASON, facts: JSONObject) = Unit

    override fun readFacts(facts: JSONObject) = reason
}
