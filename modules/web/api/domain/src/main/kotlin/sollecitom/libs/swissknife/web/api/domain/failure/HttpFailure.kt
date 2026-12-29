package sollecitom.libs.swissknife.web.api.domain.failure

import org.http4k.core.Status

/**
 * Why an HTTP request failed, as a client reads it: its code says what to do, its reason why, and its [effect] whether anything changed.
 *
 * The codes are a closed set that grows only in a major version: [Refused], [Missing], [Unavailable] and [Failed], each a group a client switches on.
 * Each group is open to reasons any part declares, each a [Declared] case made from its group's companion with exactly its facts (`HttpFailure.Refused.requestBodyTooLarge(maximumSizeInBytes)`).
 * A failure read from the wire that this reader doesn't know is [Undeclared], keeping what was sent: its group's `Unrecognised` case when its code is known, the root's [Unrecognised] otherwise.
 */
sealed interface HttpFailure {

    val effect: Effect

    /**
     * A reason a part declares: a stable [reason] name, the [status] it's answered with, its effect, and exactly its facts.
     * Each part's declared reasons implement a sealed marker of its own, so the part can prove each one has a sample checked against the published schema.
     */
    interface Declared : HttpFailure {

        val reason: ReasonName
        val status: Status
    }

    /**
     * A failure the reader has no declaration for, kept as it was sent: the [reason] name, the [status] member, and every other member in [fields] as its JSON text.
     * The status member is the body's advisory copy (RFC 9457), not the status the response arrived with.
     */
    interface Undeclared : HttpFailure {

        val reason: String?
        val status: Int?
        val fields: Map<String, String>
    }

    /** The request was refused: as a refusal applies nothing, a refused reason's effect is [Effect.NotApplied]. */
    interface Refused : HttpFailure {

        override val effect: Effect get() = Effect.NotApplied

        /** A refusal whose reason this reader doesn't know, or that came with an effect or facts other than its declared reason's, keeping the effect it was sent with. */
        data class Unrecognised(override val reason: String?, override val effect: Effect, override val status: Int?, override val fields: Map<String, String>) : Refused, Undeclared {

            init {
                requireNoCommonMembers(fields)
            }
        }

        companion object
    }

    /** What the request names doesn't exist. */
    interface Missing : HttpFailure {

        /** A failure of this code whose reason this reader doesn't know, or that came with an effect or facts other than its declared reason's. */
        data class Unrecognised(override val reason: String?, override val effect: Effect, override val status: Int?, override val fields: Map<String, String>) : Missing, Undeclared {

            init {
                requireNoCommonMembers(fields)
            }
        }

        companion object
    }

    /** The service can't take the request now; the same request can succeed later. */
    interface Unavailable : HttpFailure {

        /** A failure of this code whose reason this reader doesn't know, or that came with an effect or facts other than its declared reason's. */
        data class Unrecognised(override val reason: String?, override val effect: Effect, override val status: Int?, override val fields: Map<String, String>) : Unavailable, Undeclared {

            init {
                requireNoCommonMembers(fields)
            }
        }

        companion object
    }

    /** The service failed while handling the request. */
    interface Failed : HttpFailure {

        /** A failure of this code whose reason this reader doesn't know, or that came with an effect or facts other than its declared reason's. */
        data class Unrecognised(override val reason: String?, override val effect: Effect, override val status: Int?, override val fields: Map<String, String>) : Failed, Undeclared {

            init {
                requireNoCommonMembers(fields)
            }
        }

        companion object
    }

    /**
     * A failure whose code this reader doesn't know, kept with the [type] it was sent with: one from a newer major version, or one without a code at all (`about:blank`, RFC 9457), as a proxy or another framework answers.
     * Its effect is the one it was sent with, or [Effect.MayHaveApplied] when that's absent or unknown, so a caller never assumes nothing happened.
     */
    data class Unrecognised(val type: String, override val effect: Effect, override val reason: String?, override val status: Int?, override val fields: Map<String, String>) : Undeclared {

        init {
            requireNoCommonMembers(fields)
        }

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

private fun requireNoCommonMembers(fields: Map<String, String>) = require(fields.keys.none { it in HttpFailure.CommonMembers.names }) { "A failure's fields can't use the common members ${HttpFailure.CommonMembers.names}, but they included ${fields.keys.filter { it in HttpFailure.CommonMembers.names }}" }
