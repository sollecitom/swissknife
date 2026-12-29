package sollecitom.libs.swissknife.openapi.validation.http4k.validator.model

import com.atlassian.oai.validator.model.Response

internal interface ResponseWithHeaders : Response {

    val headers: Map<String, Collection<String>>

    /** Whether the response was sent with a body of at least one byte. */
    val hasBody: Boolean
}