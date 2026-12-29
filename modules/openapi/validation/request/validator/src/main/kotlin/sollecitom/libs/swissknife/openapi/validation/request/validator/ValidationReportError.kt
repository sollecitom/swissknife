package sollecitom.libs.swissknife.openapi.validation.request.validator

sealed class ValidationReportError(val key: String) {

    sealed class Request(key: String) : ValidationReportError(key) {

        data object MissingRequiredHeader : Request("validation.request.parameter.header.missing")

        data object UnknownHeader : Request("validation.request.parameter.header.unknown")

        data object UnknownQueryParam : Request("validation.request.parameter.query.unknown")

        data object UnknownPath : Request("validation.request.path.missing")

        data object ContentTypeNotAllowed : Request("validation.request.contentType.notAllowed")

        data object InvalidJson : Request("validation.request.body.schema.invalidJson")

        sealed class Body(key: String) : Request(key) {

            data object MissingRequiredField : Body("validation.request.body.schema.required")

            data object InvalidType : Body("validation.request.body.schema.type")

            data object UndeclaredField : Body("validation.request.body.schema.additionalProperties")
        }
    }

    sealed class Response(key: String) : ValidationReportError(key) {

        data object MissingRequiredHeader : Response("validation.response.header.missing")

        data object UnknownHeader : Response("validation.response.header.unknown")

        data object MissingContentType : Response("validation.response.contentType.missing")

        data object InvalidJson : Response("validation.response.body.schema.invalidJson")

        sealed class Body(key: String) : Response(key) {

            data object MissingRequiredField : Body("validation.response.body.schema.required")

            data object InvalidType : Body("validation.response.body.schema.type")

            data object NotTheConstant : Body("validation.response.body.schema.const")

            data object UndeclaredField : Body("validation.response.body.schema.additionalProperties")
        }
    }
}