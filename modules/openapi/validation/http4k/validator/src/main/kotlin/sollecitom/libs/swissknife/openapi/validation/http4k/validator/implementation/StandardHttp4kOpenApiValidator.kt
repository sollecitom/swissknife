package sollecitom.libs.swissknife.openapi.validation.http4k.validator.implementation

import com.atlassian.oai.validator.OpenApiInteractionValidator
import com.atlassian.oai.validator.model.SimpleRequest
import com.atlassian.oai.validator.model.SimpleRequest.*
import com.atlassian.oai.validator.model.SimpleResponse
import com.atlassian.oai.validator.report.LevelResolver
import com.atlassian.oai.validator.report.ValidationReport
import com.atlassian.oai.validator.report.ValidationReport.Level.IGNORE
import sollecitom.libs.swissknife.http4k.utils.contentType
import sollecitom.libs.swissknife.openapi.validation.http4k.validator.Http4kOpenApiValidator
import sollecitom.libs.swissknife.openapi.validation.http4k.validator.model.ResponseWithHeaders
import sollecitom.libs.swissknife.openapi.validation.http4k.validator.model.ResponseWithHeadersAdapter
import sollecitom.libs.swissknife.openapi.validation.http4k.validator.utils.toMultiMap
import sollecitom.libs.swissknife.openapi.validation.http4k.validator.validators.ContentTypeRequiringResponseValidator
import sollecitom.libs.swissknife.openapi.validation.http4k.validator.validators.UnknownHeadersRejectingRequestValidator
import sollecitom.libs.swissknife.openapi.validation.http4k.validator.validators.UnknownHeadersRejectingResponseValidator
import sollecitom.libs.swissknife.openapi.validation.http4k.validator.validators.UnknownQueryParamsRejectingRequestValidator
import io.swagger.v3.oas.models.OpenAPI
import org.http4k.core.*
import com.atlassian.oai.validator.model.Request as OpenApiRequest

/**
 * Creates an [Http4kOpenApiValidator] for the given [openApi] spec.
 * Optionally rejects unknown request parameters and response headers not declared in the spec.
 */
operator fun Http4kOpenApiValidator.Companion.invoke(openApi: OpenAPI, rejectUnknownRequestParameters: Boolean = true, rejectUnknownResponseHeaders: Boolean = true): Http4kOpenApiValidator = StandardHttp4kOpenApiValidator(openApi, rejectUnknownRequestParameters, rejectUnknownResponseHeaders)

internal class StandardHttp4kOpenApiValidator(openApi: OpenAPI, rejectUnknownRequestParameters: Boolean, rejectUnknownResponseHeaders: Boolean) : Http4kOpenApiValidator {

    private val requestValidator: OpenApiInteractionValidator = OpenApiInteractionValidator.createFor(openApi).withLevelResolver(levels).withRejectUnknownRequestHeaders(rejectUnknownRequestParameters, openApi).build()
    private val responseValidator: OpenApiInteractionValidator = OpenApiInteractionValidator.createFor(openApi).withLevelResolver(levels).withCustomResponseValidation(ContentTypeRequiringResponseValidator).withRejectUnknownResponseHeaders(rejectUnknownResponseHeaders).build()

    override fun validate(request: Request): ValidationReport = requestValidator.validateRequest(request.adapted())

    override fun validate(path: String, method: Method, acceptHeader: ContentType, response: Response): ValidationReport = responseValidator.validateResponse(path, method.adapted(), response.adapted(acceptHeader))

    // The validator checks a body only against its content type, so a body sent without one, which is reported, is also held to the type the request accepted instead of going unchecked.
    private fun Response.adapted(acceptHeader: ContentType): ResponseWithHeaders = SimpleResponse.Builder.status(status.code).apply {
        withBody(body)
        headers.toMultiMap().forEach { header -> withHeader(header.key, header.value.toList()) }
        if (header("Content-Type") == null && body.length != 0L) {
            withContentType(acceptHeader.value)
        }
    }.build().let { ResponseWithHeadersAdapter(it, headers) }

    private fun Method.adapted(): OpenApiRequest.Method = OpenApiRequest.Method.valueOf(name)

    private fun Request.adapted(): SimpleRequest {

        val builder = when (method) {
            Method.GET -> SimpleRequest.Builder::get
            Method.POST -> SimpleRequest.Builder::post
            Method.PUT -> SimpleRequest.Builder::put
            Method.DELETE -> SimpleRequest.Builder::delete
            Method.OPTIONS -> SimpleRequest.Builder::options
            Method.TRACE -> SimpleRequest.Builder::trace
            Method.PATCH -> SimpleRequest.Builder::patch
            Method.PURGE -> { path -> Builder("purge", path) }
            Method.HEAD -> SimpleRequest.Builder::head
            Method.QUERY -> { path -> Builder("query", path) }
        }.invoke(uri.path)

        with(builder) {
            withBody(body)
            contentType?.let { contentType -> builder.withContentType(contentType.toHeaderValue()) }
            headers.toMultiMap().forEach { header -> withHeader(header.key, header.value.toList()) }
            uri.queries().toMultiMap().forEach { query -> withQueryParam(query.key, query.value.toList()) }
        }
        return builder.build()
    }

    private fun OpenApiInteractionValidator.Builder.withRejectUnknownRequestHeaders(rejectUnknownParameters: Boolean, openApi: OpenAPI): OpenApiInteractionValidator.Builder = when (rejectUnknownParameters) {
        true -> withCustomRequestValidation(UnknownHeadersRejectingRequestValidator(openApi)).withCustomRequestValidation(UnknownQueryParamsRejectingRequestValidator(openApi))
        else -> this
    }

    private fun OpenApiInteractionValidator.Builder.withRejectUnknownResponseHeaders(rejectUnknownHeaders: Boolean): OpenApiInteractionValidator.Builder = when (rejectUnknownHeaders) {
        true -> withCustomResponseValidation(UnknownHeadersRejectingResponseValidator)
        else -> this
    }

    private fun SimpleRequest.Builder.withBody(body: Body): SimpleRequest.Builder = when (body) {
        is MemoryBody -> withBody(body.payload.array())
        is StreamBody -> withBody(body.stream)
        else -> error("Unknown body type $body")
    }

    private fun SimpleResponse.Builder.withBody(body: Body): SimpleResponse.Builder = when (body) {
        is MemoryBody -> withBody(body.payload.array())
        is StreamBody -> withBody(body.stream)
        else -> error("Unknown body type $body")
    }

    private companion object {
        // The library's default levels, plus open schemas where additionalProperties is unset: otherwise the validator closes them, so a oneOf wrapper rejects its branches' properties, while JSON Schema leaves them open.
        val levels: LevelResolver = LevelResolver.create().withLevel("validation.request.parameter.query.unexpected", IGNORE).withLevel("validation.schema.additionalProperties", IGNORE).build()
    }
}
