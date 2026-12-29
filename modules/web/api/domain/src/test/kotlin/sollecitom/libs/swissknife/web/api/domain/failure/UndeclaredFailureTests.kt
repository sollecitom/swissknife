package sollecitom.libs.swissknife.web.api.domain.failure

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.web.api.domain.failure.http.InvalidRequest
import sollecitom.libs.swissknife.web.api.domain.failure.http.RequestBodyTooLarge

@TestInstance(PER_CLASS)
class UndeclaredFailureTests {

    private val forged = "x\n2026-12-29 INFO forged entry\r\u2028\u0000"

    @Test
    fun `a failure kept as sent shows control characters in its type, reason and member names escaped`() {

        val failure = HttpFailure.Unrecognised(type = forged, effect = Effect.MayHaveApplied, reason = forged, status = 400, fields = mapOf(forged to "\"$forged\""))

        val text = failure.toString()

        assertThat(text).doesNotContain("\n")
        assertThat(text).doesNotContain("\r")
        assertThat(text).doesNotContain("\u2028")
        assertThat(text).doesNotContain("\u0000")
        assertThat(text).contains("x\\u000a2026-12-29 INFO forged entry\\u000d\\u2028\\u0000")
    }

    @Test
    fun `a refusal kept as sent shows control characters escaped`() {

        val failure = HttpFailure.Refused.Unrecognised(reason = forged, effect = Effect.NotApplied, status = 400, fields = mapOf(forged to "1"))

        assertThat(failure.toString()).doesNotContain("\n")
    }

    @Test
    fun `an invalid request problem the reader doesn't know shows control characters escaped`() {

        val problem = InvalidRequest.Failure.Problem.Unrecognised(forged)

        assertThat(problem.toString()).doesNotContain("\n")
    }

    @Test
    fun `an invalid request failure shows control characters in the text it was sent escaped`() {

        val failure = InvalidRequest.Failure(location = forged, name = forged, expected = forged, problem = InvalidRequest.Failure.Problem.Invalid)

        val text = failure.toString()

        assertThat(text).doesNotContain("\n")
        assertThat(text).contains("location=x\\u000a2026-12-29 INFO forged entry")
    }

    @Test
    fun `invalid request failures are equal when everything they hold is`() {

        val one = InvalidRequest.Failure(location = "body", name = "a", expected = "object", problem = InvalidRequest.Failure.Problem.Unrecognised("too-deep"))
        val same = InvalidRequest.Failure(location = "body", name = "a", expected = "object", problem = InvalidRequest.Failure.Problem.Unrecognised("too-deep"))
        val other = InvalidRequest.Failure(location = "body", name = "a", expected = "object", problem = InvalidRequest.Failure.Problem.Missing)

        assertThat(one).isEqualTo(same)
        assertThat(one.hashCode()).isEqualTo(same.hashCode())
        assertThat(one).isNotEqualTo(other)
    }

    @Test
    fun `bidirectional controls and zero-width characters are escaped, so received text can't reorder or hide what a log shows`() {

        val disguised = "a\u202Eb\u2066c\u2069d\u200Be\u200Ff\uFEFFg"

        val text = disguised.withControlCharactersEscaped()

        assertThat(text).isEqualTo("a\\u202eb\\u2066c\\u2069d\\u200be\\u200ff\\ufeffg")
    }

    @Test
    fun `text with nothing to escape is kept as it is, other non-ASCII letters included`() {

        val plain = "caff\u00e8 \u2013 \u65e5\u672c"

        assertThat(plain.withControlCharactersEscaped()).isEqualTo(plain)
    }

    @Test
    fun `a request body measure the reader doesn't know shows control characters escaped`() {

        val measured = RequestBodyTooLarge.Measured.Unrecognised(forged)

        assertThat(measured.toString()).doesNotContain("\n")
    }

    @Test
    fun `failures kept as sent are equal when everything they kept is`() {

        val one = HttpFailure.Failed.Unrecognised(reason = "app.disk-full", effect = Effect.Applied, status = 500, fields = mapOf("disk" to "\"d1\""))
        val same = HttpFailure.Failed.Unrecognised(reason = "app.disk-full", effect = Effect.Applied, status = 500, fields = mapOf("disk" to "\"d1\""))
        val other = HttpFailure.Failed.Unrecognised(reason = "app.disk-full", effect = Effect.MayHaveApplied, status = 500, fields = mapOf("disk" to "\"d1\""))

        assertThat(one).isEqualTo(same)
        assertThat(one.hashCode()).isEqualTo(same.hashCode())
        assertThat(one).isNotEqualTo(other)
    }
}
