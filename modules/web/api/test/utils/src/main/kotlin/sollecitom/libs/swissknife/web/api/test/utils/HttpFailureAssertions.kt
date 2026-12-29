package sollecitom.libs.swissknife.web.api.test.utils

import assertk.Assert
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEqualTo
import org.http4k.core.ContentType
import org.http4k.core.Response
import org.json.JSONObject
import sollecitom.libs.swissknife.json.utils.serde.JsonDeserializer
import sollecitom.libs.swissknife.web.api.domain.failure.Effect
import sollecitom.libs.swissknife.web.api.domain.failure.HttpFailure
import sollecitom.libs.swissknife.web.api.utils.APPLICATION_PROBLEM_JSON
import sollecitom.libs.swissknife.web.api.utils.receivedFailure

/** Asserts the response answers [expected], read by [deserializer]: its status, `application/problem+json`, a body with exactly that failure, and a body `status` member equal to the response's status. */
fun Assert<Response>.isFailure(expected: HttpFailure.Declared, deserializer: JsonDeserializer<HttpFailure>) = isFailureOf<HttpFailure.Declared>(deserializer).isEqualTo(expected)

/**
 * Asserts the response answers a failure of the declared reason [REASON], read by [deserializer], as problem JSON, with a body `status` member equal to the response's status and the reason's own, and gives the failure for asserting its facts.
 * A service never answers a status its body contradicts, so a mismatch fails here, though a reader accepts one from an intermediary.
 */
inline fun <reified REASON : HttpFailure.Declared> Assert<Response>.isFailureOf(deserializer: JsonDeserializer<HttpFailure>): Assert<REASON> = transform { response ->

    assertThat(response.header("Content-Type")).isEqualTo(ContentType.APPLICATION_PROBLEM_JSON.toHeaderValue())
    assertThat(JSONObject(response.bodyString()).opt(HttpFailure.CommonMembers.STATUS)).isEqualTo(response.status.code)
    val received = response.receivedFailure(deserializer)
    assertThat(received.failure).isInstanceOf<REASON>()
    val failure = received.failure as REASON
    assertThat(failure.status).isEqualTo(response.status)
    failure
}

/**
 * Asserts a declared reason's effect follows from its code: a refusal, a missing thing or an unavailable service applied nothing, and a failure may have applied, or did.
 * A part runs it on each of its reasons' samples, since an interface can't stop a reason from declaring another effect.
 */
fun Assert<HttpFailure>.hasTheEffectOfItsCode() = given { failure ->

    when (failure) {
        is HttpFailure.Refused, is HttpFailure.Missing, is HttpFailure.Unavailable -> assertThat(failure.effect).isEqualTo(Effect.NotApplied)
        is HttpFailure.Failed -> assertThat(failure.effect).isNotEqualTo(Effect.NotApplied)
        is HttpFailure.Unrecognised -> Unit // without a code there's no effect it follows from
    }
}
