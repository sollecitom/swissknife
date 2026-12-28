package sollecitom.libs.swissknife.openapi.validation.http4k.validator

import assertk.assertThat
import sollecitom.libs.swissknife.openapi.parser.OpenApiReader
import sollecitom.libs.swissknife.openapi.validation.http4k.validator.implementation.invoke
import sollecitom.libs.swissknife.openapi.validation.request.validator.ValidationReportError
import sollecitom.libs.swissknife.openapi.validation.request.validator.test.utils.containsOnly
import sollecitom.libs.swissknife.openapi.validation.request.validator.test.utils.hasNoErrors
import org.http4k.core.Method
import org.http4k.core.Request
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class Http4kRequestBodyOpenApiValidationTests {

    private val openApi = OpenApiReader.parseContent(
        """
        openapi: 3.1.0
        info:
          title: Things
          version: "1.0"
        paths:
          /things:
            post:
              requestBody:
                required: true
                content:
                  application/json:
                    schema:
                      type: object
                      additionalProperties: false
                      required: [name]
                      properties:
                        name:
                          type: string
              responses:
                "204":
                  description: Accepted
          /outcomes:
            post:
              requestBody:
                required: true
                content:
                  application/json:
                    schema:
                      type: object
                      required: [failed]
                      properties:
                        failed:
                          type: boolean
                      oneOf:
                        - type: object
                          additionalProperties: false
                          required: [reason, failed]
                          properties:
                            reason:
                              const: no-account
                            failed:
                              const: true
              responses:
                "204":
                  description: Accepted
        """.trimIndent()
    )
    private val validator = Http4kOpenApiValidator(openApi = openApi, rejectUnknownRequestParameters = false)

    @Test
    fun `are confirmed valid when the body matches a oneOf branch of a schema that leaves additional properties unset`() {

        val request = Request(Method.POST, OUTCOMES_PATH).header("Content-Type", "application/json").body("""{"reason":"no-account","failed":true}""")

        val report = validator.validate(request)

        assertThat(report).hasNoErrors()
    }

    @Test
    fun `are rejected as invalid when the body has a field its schema doesn't declare and doesn't allow`() {

        val request = Request(Method.POST, THINGS_PATH).header("Content-Type", "application/json").body("""{"name":"thing","colour":"red"}""")

        val report = validator.validate(request)

        assertThat(report).containsOnly(ValidationReportError.Request.Body.UndeclaredField)
    }

    private companion object {
        const val THINGS_PATH = "/things"
        const val OUTCOMES_PATH = "/outcomes"
    }
}
