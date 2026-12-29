package sollecitom.libs.swissknife.web.api.domain.failure

import org.http4k.core.Status

/**
 * Why an HTTP request failed, as a client reads it: its code says what to do, its reason why, and its [effect] whether anything changed.
 *
 * The codes are a closed set that grows only in a major version: [Refused], [Missing], [Unavailable] and [Failed], each a group a client switches on, and [Unrecognised] for a code this reader doesn't know; a `when` over them is exhaustive.
 * Each group is open to reasons any part declares, each also [Declared], made from its group's companion with exactly its facts (`HttpFailure.Refused.requestBodyTooLarge(…)`).
 * A failure read from the wire that this reader doesn't know is [Undeclared], keeping what was sent: its group's `Unrecognised` case when its code is known, the root's [Unrecognised] otherwise.
 */
sealed interface HttpFailure {

    /**
     * Whether anything changed. For a received failure it's what the `effect` member said, or [Effect.MayHaveApplied] when that was absent or unknown: never inferred from the code or the status.
     * A declared reason's effect follows from its code (a refusal applied nothing; a failure may have applied), which the web API test utilities check for every sample.
     */
    val effect: Effect

    /**
     * A reason a part declares, a facet every declared failure has besides its code: a stable [reason] name, the [status] it's answered with, and exactly its facts.
     * Each part's declared reasons implement a sealed marker of its own, so the part can prove each one has a sample checked against the schema it publishes.
     */
    interface Declared {

        val reason: ReasonName
        val status: Status
    }

    /**
     * A failure the reader has no declaration for, kept as it was sent: the [reason] name, the [status] member, and every other member in [fields] as its JSON text.
     * Only a reader makes these. The status member is the body's advisory copy (RFC 9457), not the status the response arrived with.
     */
    sealed interface Undeclared {

        val reason: String?
        val status: Int?
        val fields: Map<String, String>
    }

    /** The request was refused. A refused reason declared by a part applied nothing, so its effect is [Effect.NotApplied]; a received refusal's effect is whatever its `effect` member said. */
    interface Refused : HttpFailure {

        override val effect: Effect get() = Effect.NotApplied

        /** A refusal whose reason this reader doesn't know, or that came with an effect or facts other than its declared reason's, keeping the effect it was sent with. */
        class Unrecognised(override val reason: String?, override val effect: Effect, override val status: Int?, override val fields: Map<String, String>) : Refused, Undeclared {

            init {
                requireNoCommonMembers(fields)
            }

            override fun equals(other: Any?) = other is Unrecognised && sameAs(other)
            override fun hashCode() = undeclaredHashCode()
            override fun toString() = undeclaredText("HttpFailure.Refused.Unrecognised")
        }

        companion object
    }

    /** What the request names doesn't exist. */
    interface Missing : HttpFailure {

        /** A failure of this code whose reason this reader doesn't know, or that came with an effect or facts other than its declared reason's. */
        class Unrecognised(override val reason: String?, override val effect: Effect, override val status: Int?, override val fields: Map<String, String>) : Missing, Undeclared {

            init {
                requireNoCommonMembers(fields)
            }

            override fun equals(other: Any?) = other is Unrecognised && sameAs(other)
            override fun hashCode() = undeclaredHashCode()
            override fun toString() = undeclaredText("HttpFailure.Missing.Unrecognised")
        }

        companion object
    }

    /** The service can't take the request now; the same request can succeed later. */
    interface Unavailable : HttpFailure {

        /** A failure of this code whose reason this reader doesn't know, or that came with an effect or facts other than its declared reason's. */
        class Unrecognised(override val reason: String?, override val effect: Effect, override val status: Int?, override val fields: Map<String, String>) : Unavailable, Undeclared {

            init {
                requireNoCommonMembers(fields)
            }

            override fun equals(other: Any?) = other is Unrecognised && sameAs(other)
            override fun hashCode() = undeclaredHashCode()
            override fun toString() = undeclaredText("HttpFailure.Unavailable.Unrecognised")
        }

        companion object
    }

    /** The service failed while handling the request. */
    interface Failed : HttpFailure {

        /** A failure of this code whose reason this reader doesn't know, or that came with an effect or facts other than its declared reason's. */
        class Unrecognised(override val reason: String?, override val effect: Effect, override val status: Int?, override val fields: Map<String, String>) : Failed, Undeclared {

            init {
                requireNoCommonMembers(fields)
            }

            override fun equals(other: Any?) = other is Unrecognised && sameAs(other)
            override fun hashCode() = undeclaredHashCode()
            override fun toString() = undeclaredText("HttpFailure.Failed.Unrecognised")
        }

        companion object
    }

    /**
     * A failure whose code this reader doesn't know, kept with the [type] it was sent with: one from a newer major version, or one without a code at all (`about:blank`, RFC 9457), as a proxy or another framework answers.
     * Its effect is the one it was sent with, or [Effect.MayHaveApplied] when that's absent or unknown, so a caller never assumes nothing happened.
     */
    class Unrecognised(val type: String, override val effect: Effect, override val reason: String?, override val status: Int?, override val fields: Map<String, String>) : HttpFailure, Undeclared {

        init {
            requireNoCommonMembers(fields)
        }

        override fun equals(other: Any?) = other is Unrecognised && type == other.type && sameAs(other)
        override fun hashCode() = 31 * type.hashCode() + undeclaredHashCode()
        override fun toString() = undeclaredText("HttpFailure.Unrecognised", type = type)

        companion object {
            /** The type of a failure with no meaning beyond its HTTP status, which a body without a `type` member has (RFC 9457 §3.1.1). */
            const val ABOUT_BLANK = "about:blank"
        }
    }

    /** The members every failure body carries, which no reason's facts may use. */
    object CommonMembers {

        const val TYPE = "type"
        const val REASON = "reason"
        const val STATUS = "status"
        const val EFFECT = "effect"

        val names: Set<String> = setOf(TYPE, REASON, STATUS, EFFECT)
    }

    companion object
}

private fun requireNoCommonMembers(fields: Map<String, String>) = require(fields.keys.none { it in HttpFailure.CommonMembers.names }) { "A failure's fields can't use the common members ${HttpFailure.CommonMembers.names}, but they included ${fields.keys.filter { it in HttpFailure.CommonMembers.names }.map(String::withControlCharactersEscaped)}" }

private fun <FAILURE> FAILURE.sameAs(other: FAILURE): Boolean where FAILURE : HttpFailure, FAILURE : HttpFailure.Undeclared = reason == other.reason && effect == other.effect && status == other.status && fields == other.fields

private fun <FAILURE> FAILURE.undeclaredHashCode(): Int where FAILURE : HttpFailure, FAILURE : HttpFailure.Undeclared = listOf(reason, effect, status, fields).hashCode()

// What was sent is attacker-chosen text that ends up in logs, so a control character (a line break forging a log line, say) is shown escaped.
private fun <FAILURE> FAILURE.undeclaredText(name: String, type: String? = null): String where FAILURE : HttpFailure, FAILURE : HttpFailure.Undeclared {

    val typeText = type?.let { "type=${it.withControlCharactersEscaped()}, " }.orEmpty()
    val fieldsText = fields.entries.joinToString(prefix = "{", postfix = "}") { (name, value) -> "${name.withControlCharactersEscaped()}=${value.withControlCharactersEscaped()}" }
    return "$name(${typeText}reason=${reason?.withControlCharactersEscaped()}, effect=$effect, status=$status, fields=$fieldsText)"
}

/**
 * This text with every control character written as a `\uXXXX` escape, so text another party sent can't forge a log line or disguise one.
 * Escaped: ISO controls, line and paragraph separators, bidirectional controls (which reorder what a reader sees) and zero-width characters (which hide text).
 * For a part's own failure facts holding received text, in their `toString`.
 */
fun String.withControlCharactersEscaped(): String = buildString(length) {
    for (character in this@withControlCharactersEscaped) {
        if (character.mustBeEscaped()) append("\\u%04x".format(character.code)) else append(character)
    }
}

private fun Char.mustBeEscaped() = isISOControl() || this in LINE_AND_PARAGRAPH_SEPARATORS || this in BIDIRECTIONAL_EMBEDDINGS_AND_OVERRIDES || this in BIDIRECTIONAL_ISOLATES || this in ZERO_WIDTH_CHARACTERS || this == BYTE_ORDER_MARK

private val LINE_AND_PARAGRAPH_SEPARATORS = '\u2028'..'\u2029'
private val BIDIRECTIONAL_EMBEDDINGS_AND_OVERRIDES = '\u202A'..'\u202E'
private val BIDIRECTIONAL_ISOLATES = '\u2066'..'\u2069'
private val ZERO_WIDTH_CHARACTERS = '\u200B'..'\u200F'
private const val BYTE_ORDER_MARK = '\uFEFF'
