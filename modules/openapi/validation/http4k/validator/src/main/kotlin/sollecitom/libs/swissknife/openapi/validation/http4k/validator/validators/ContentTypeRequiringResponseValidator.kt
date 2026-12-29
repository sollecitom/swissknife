package sollecitom.libs.swissknife.openapi.validation.http4k.validator.validators

import com.atlassian.oai.validator.interaction.response.CustomResponseValidator
import com.atlassian.oai.validator.model.ApiOperation
import com.atlassian.oai.validator.model.Body
import com.atlassian.oai.validator.model.Response
import com.atlassian.oai.validator.report.ValidationReport
import sollecitom.libs.swissknife.openapi.validation.http4k.validator.model.ResponseWithHeaders
import sollecitom.libs.swissknife.openapi.validation.request.validator.ValidationReportError

// A body sent without a content type leaves the client guessing how to read it, whatever the specification declares.
internal object ContentTypeRequiringResponseValidator : CustomResponseValidator {

    override fun validate(response: Response, apiOperation: ApiOperation): ValidationReport = when {
        response.hasBody() && !(response as ResponseWithHeaders).hasContentType() -> ValidationReport.singleton(CustomValidation.message(ValidationReportError.Response.MissingContentType.key, "The response has a body but no Content-Type header"))
        else -> ValidationReport.empty()
    }

    private fun Response.hasBody() = responseBody.map(Body::hasBody).orElse(false)

    // The headers the response was sent with, before a missing content type is filled in to check the body.
    private fun ResponseWithHeaders.hasContentType() = headers.keys.any { it.equals(CONTENT_TYPE, ignoreCase = true) }

    private const val CONTENT_TYPE = "Content-Type"
}
