package sollecitom.libs.swissknife.web.api.domain.failure.http

import org.http4k.core.Status
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.domain.failure.ReasonName
import sollecitom.libs.swissknife.web.api.domain.failure.withControlCharactersEscaped

/**
 * Parts of the request are missing or invalid, each one of the [failures], in the order the request's lenses reported them.
 * A failure names the part by the lens's own metadata, never by what the request held, which can repeat what the client sent.
 */
data class InvalidRequest(val failures: List<Failure>) : HttpFailure.Refused, HttpReason {

    override val reason get() = NAME
    override val status get() = Status.BAD_REQUEST

    /**
     * The part at [location] (`query`, `header`, `body`, …) named [name] is missing or invalid, as [problem] says, where a value of the [expected] type (`string`, `object`, …) is required.
     * A plain class, not a data class: a received failure holds text the other party chose, so [toString] shows its control characters escaped.
     */
    class Failure(val location: String, val name: String, val expected: String, val problem: Problem) {

        override fun equals(other: Any?) = other is Failure && location == other.location && name == other.name && expected == other.expected && problem == other.problem
        override fun hashCode() = listOf(location, name, expected, problem).hashCode()
        override fun toString() = "InvalidRequest.Failure(location=${location.withControlCharactersEscaped()}, name=${name.withControlCharactersEscaped()}, expected=${expected.withControlCharactersEscaped()}, problem=$problem)"

        sealed interface Problem {

            /** A required part is absent. */
            data object Missing : Problem

            /** A part is present, but not of the [expected] type. */
            data object Invalid : Problem

            /** A problem this reader doesn't know, from a newer version, kept by its [name], so the failure keeps its reason. */
            class Unrecognised(val name: String) : Problem {

                override fun equals(other: Any?) = other is Unrecognised && name == other.name
                override fun hashCode() = name.hashCode()
                override fun toString() = "InvalidRequest.Failure.Problem.Unrecognised(name=${name.withControlCharactersEscaped()})"
            }
        }
    }

    companion object {
        val NAME = ReasonName("http.invalid-request")
    }
}

/** Makes an [InvalidRequest]. */
fun HttpFailure.Refused.Companion.invalidRequest(failures: List<InvalidRequest.Failure>): InvalidRequest = InvalidRequest(failures)
