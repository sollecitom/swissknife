package sollecitom.libs.swissknife.openapi.checking.tests.sets

import assertk.assertThat
import assertk.assertions.isEqualTo
import io.swagger.v3.core.util.Json
import io.swagger.v3.oas.models.PathItem.HttpMethod.POST
import io.swagger.v3.oas.models.examples.Example
import io.swagger.v3.oas.models.media.ObjectSchema
import io.swagger.v3.oas.models.media.Schema
import io.swagger.v3.oas.models.media.StringSchema
import io.swagger.v3.oas.models.media.JsonSchema as SwaggerJsonSchema
import io.swagger.v3.oas.models.parameters.Parameter
import sollecitom.libs.swissknife.compliance.checker.domain.checkAgainstRules
import sollecitom.libs.swissknife.json.utils.JsonSchema
import sollecitom.libs.swissknife.compliance.checker.test.utils.isCompliant
import sollecitom.libs.swissknife.compliance.checker.test.utils.isNotCompliantWithOnlyViolation
import sollecitom.libs.swissknife.openapi.builder.*
import sollecitom.libs.swissknife.openapi.checking.checker.rules.DisallowReservedCharactersInParameterValuesRule
import sollecitom.libs.swissknife.openapi.checking.checker.rules.ExamplesSchemaComplianceRule
import sollecitom.libs.swissknife.openapi.checking.checker.rules.MandatoryRequestBodyContentMediaTypesRule
import sollecitom.libs.swissknife.openapi.checking.checker.rules.MandatoryVersioningPathPrefixRule
import io.swagger.v3.oas.models.OpenAPI
import org.junit.jupiter.api.Nested
import sollecitom.libs.swissknife.openapi.parser.OpenApiReader
import java.nio.file.Files
import kotlin.io.path.writeText
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class OpenApiRulesTests {

    @Nested
    @TestInstance(PER_CLASS)
    inner class DisallowReservedCharactersInParameterName {

        @Test
        fun `applies to parameters declared for the whole path`() {

            val api = buildOpenApi {
                path("/things") {
                    parameters = listOf(Parameter().name("filter").`in`("query").allowReserved(true))
                    get {
                        responses {
                            status(200) {
                                description("Found")
                            }
                        }
                    }
                }
            }

            val result = api.checkAgainstRules(DisallowReservedCharactersInParameterValuesRule)

            assertThat(result).isNotCompliantWithOnlyViolation<DisallowReservedCharactersInParameterValuesRule.Violation, OpenAPI> { violation ->
                assertThat(violation.parameter.name).isEqualTo("filter")
            }
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class MandatoryVersioningPathPrefix {

        private val rule = MandatoryVersioningPathPrefixRule()

        @Test
        fun `accepts a version with multiple digits`() {

            val api = buildOpenApi { path("/v10/things") }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isCompliant()
        }

        @Test
        fun `rejects a version that is not a prefix of the path`() {

            val api = buildOpenApi { path("/things/v1/details") }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isNotCompliantWithOnlyViolation(MandatoryVersioningPathPrefixRule.Violation("/things/v1/details", 1))
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class MandatoryRequestBodyContentMediaTypes {

        @Test
        fun `rejects a request body without content`() {

            val api = buildOpenApi {
                path("/things") {
                    post {
                        requestBody {
                            description = "The thing to add."
                        }
                    }
                }
            }

            val result = api.checkAgainstRules(MandatoryRequestBodyContentMediaTypesRule(methodsToCheck = setOf(POST)))

            assertThat(result).isNotCompliantWithOnlyViolation<MandatoryRequestBodyContentMediaTypesRule.Violation, OpenAPI> { violation ->
                assertThat(violation.operation.pathName).isEqualTo("/things")
            }
        }
    }

    @Nested
    @TestInstance(PER_CLASS)
    inner class ExamplesSchemaCompliance {

        private val rule = ExamplesSchemaComplianceRule(mediaTypesToCheck = setOf("application/json"))

        @Test
        fun `accepts an array example that complies with its schema`() {

            val api = apiWithResponseMediaType {
                schema = Schema<Any>().`$ref`("#/components/schemas/Things")
                examples = mapOf("Things" to Example().value(Json.mapper().readTree("""[{"id":1}]""")))
            }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isCompliant()
        }

        @Test
        fun `rejects an array example that does not comply with its schema`() {

            val api = apiWithResponseMediaType {
                schema = Schema<Any>().`$ref`("#/components/schemas/Things")
                examples = mapOf("Things" to Example().value(Json.mapper().readTree("""[{"name":"a"}]""")))
            }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isNotCompliantWithOnlyViolation<ExamplesSchemaComplianceRule.IncompatibleJsonSchemaViolation, OpenAPI> { violation ->
                assertThat(violation.example.name).isEqualTo("Things")
            }
        }

        @Test
        fun `accepts a scalar example that complies with its schema`() {

            val api = apiWithResponseMediaType {
                schema = Schema<Any>().`$ref`("#/components/schemas/Code")
                examples = mapOf("Code" to Example().value(Json.mapper().readTree(""" "ABC" """)))
            }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isCompliant()
        }

        @Test
        fun `rejects a scalar example that does not comply with its schema`() {

            val api = apiWithResponseMediaType {
                schema = Schema<Any>().`$ref`("#/components/schemas/Code")
                examples = mapOf("Code" to Example().value("ABCD"))
            }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isNotCompliantWithOnlyViolation<ExamplesSchemaComplianceRule.IncompatibleJsonSchemaViolation, OpenAPI> { violation ->
                assertThat(violation.example.name).isEqualTo("Code")
            }
        }

        @Test
        fun `rejects a scalar example of the wrong type`() {

            val api = apiWithResponseMediaType {
                schema = Schema<Any>().`$ref`("#/components/schemas/Code")
                examples = mapOf("Code" to Example().value(1))
            }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isNotCompliantWithOnlyViolation<ExamplesSchemaComplianceRule.IncompatibleJsonSchemaViolation, OpenAPI> { violation ->
                assertThat(violation.example.name).isEqualTo("Code")
            }
        }

        @Test
        fun `validates a parameter example against an inline scalar schema`() {

            val api = apiWithHeaderParameter(examples = mapOf("Valid" to Example().value("abc"), "TooLong" to Example().value("abcd")))

            val result = api.checkAgainstRules(rule)

            assertThat(result).isNotCompliantWithOnlyViolation<ExamplesSchemaComplianceRule.IncompatibleJsonSchemaViolation, OpenAPI> { violation ->
                assertThat(violation.example.name).isEqualTo("TooLong")
            }
        }

        @Test
        fun `ignores examples with an external value`() {

            val api = apiWithResponseMediaType {
                schema = Schema<Any>().`$ref`("#/components/schemas/Things")
                examples = mapOf("Things" to Example().externalValue("https://example.com/things.json"))
            }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isCompliant()
        }

        @Test
        fun `checks a structured JSON media type, such as a problem JSON one, like a JSON one`() {

            val problemJsonRule = ExamplesSchemaComplianceRule(mediaTypesToCheck = setOf("application/problem+json"))
            val api = apiWithResponseMediaType(mediaTypeName = "application/problem+json") {
                schema = Schema<Any>().`$ref`("#/components/schemas/Things")
                examples = mapOf("Things" to Example().value(Json.mapper().readTree("""[{"name":"a"}]""")))
            }

            val result = api.checkAgainstRules(problemJsonRule)

            assertThat(result).isNotCompliantWithOnlyViolation<ExamplesSchemaComplianceRule.IncompatibleJsonSchemaViolation, OpenAPI> { violation ->
                assertThat(violation.example.name).isEqualTo("Things")
            }
        }

        @Test
        fun `accepts a structured JSON media type's example that complies with its schema`() {

            val problemJsonRule = ExamplesSchemaComplianceRule(mediaTypesToCheck = setOf("application/problem+json"))
            val api = apiWithResponseMediaType(mediaTypeName = "application/problem+json") {
                schema = Schema<Any>().`$ref`("#/components/schemas/Things")
                examples = mapOf("Things" to Example().value(Json.mapper().readTree("""[{"id":1}]""")))
            }

            val result = api.checkAgainstRules(problemJsonRule)

            assertThat(result).isCompliant()
        }

        @Test
        fun `reports an example nested deeper than validation allows`() {

            val nested = (2..JsonSchema.DEFAULT_MAX_VALIDATED_NESTING_DEPTH + 1).fold(mapOf<String, Any>()) { inner, _ -> mapOf("a" to inner) }
            val api = apiWithResponseMediaType {
                schema = ObjectSchema()
                example = nested
            }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isNotCompliantWithOnlyViolation<ExamplesSchemaComplianceRule.UnvalidatedJsonViolation, OpenAPI> { violation ->
                assertThat(violation.location).isEqualTo(ExamplesSchemaComplianceRule.Location.ResponseBody("200"))
            }
        }

        @Test
        fun `validates a single example against an inline schema of a structured JSON media type`() {

            val problemJsonRule = ExamplesSchemaComplianceRule(mediaTypesToCheck = setOf("application/problem+json"))
            val api = apiWithResponseMediaType(mediaTypeName = "application/problem+json") {
                schema = ObjectSchema().addProperty("reason", StringSchema()).addRequiredItem("reason")
                example = mapOf("type" to "/problems/refused")
            }

            val result = api.checkAgainstRules(problemJsonRule)

            assertThat(result).isNotCompliantWithOnlyViolation<ExamplesSchemaComplianceRule.IncompatibleJsonSchemaViolation, OpenAPI> { violation ->
                assertThat(violation.location).isEqualTo(ExamplesSchemaComplianceRule.Location.ResponseBody("200"))
            }
        }

        @Test
        fun `refuses an example of another JSON type under an inline OpenAPI 3_1 string schema`() {

            val api = apiWithResponseMediaType {
                schema = SwaggerJsonSchema().types(setOf("string"))
                example = 42
            }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isNotCompliantWithOnlyViolation<ExamplesSchemaComplianceRule.IncompatibleJsonSchemaViolation, OpenAPI> { violation ->
                assertThat(violation.example.name).isEqualTo("<unnamed single example>")
            }
        }

        @Test
        fun `accepts a string example under an inline OpenAPI 3_1 string schema`() {

            val api = apiWithResponseMediaType {
                schema = SwaggerJsonSchema().types(setOf("string"))
                example = "abc"
            }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isCompliant()
        }

        @Test
        fun `refuses a parameter example of another JSON type under an inline OpenAPI 3_1 string schema`() {

            val api = apiWithHeaderParameter(examples = mapOf("Valid" to Example().value("abc"), "Number" to Example().value(42)))

            val result = api.checkAgainstRules(rule)

            assertThat(result).isNotCompliantWithOnlyViolation<ExamplesSchemaComplianceRule.IncompatibleJsonSchemaViolation, OpenAPI> { violation ->
                assertThat(violation.example.name).isEqualTo("Number")
            }
        }

        @Test
        fun `refuses an example other than the constant an inline OpenAPI 3_1 schema requires`() {

            val api = apiWithResponseMediaType {
                schema = SwaggerJsonSchema().apply { setConst("expected") }
                example = "another"
            }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isNotCompliantWithOnlyViolation<ExamplesSchemaComplianceRule.IncompatibleJsonSchemaViolation, OpenAPI> { violation ->
                assertThat(violation.example.name).isEqualTo("<unnamed single example>")
            }
        }

        @Test
        fun `refuses an example of none of the JSON types an inline OpenAPI 3_1 schema allows`() {

            val api = apiWithResponseMediaType {
                schema = SwaggerJsonSchema().types(setOf("string", "null"))
                example = 42
            }

            val result = api.checkAgainstRules(rule)

            assertThat(result).isNotCompliantWithOnlyViolation<ExamplesSchemaComplianceRule.IncompatibleJsonSchemaViolation, OpenAPI> { violation ->
                assertThat(violation.example.name).isEqualTo("<unnamed single example>")
            }
        }

        @Test
        fun `checks an example against an external schema the parser resolved into an OpenAPI 3_1 one`() {

            val api = parsedApiReferencingAnExternalSchema(exampleText = "42")

            val result = api.checkAgainstRules(rule)

            assertThat(result).isNotCompliantWithOnlyViolation<ExamplesSchemaComplianceRule.IncompatibleJsonSchemaViolation, OpenAPI> { violation ->
                assertThat(violation.location).isEqualTo(ExamplesSchemaComplianceRule.Location.ResponseBody("200"))
            }
        }

        @Test
        fun `accepts an example that complies with an external schema the parser resolved into an OpenAPI 3_1 one`() {

            val api = parsedApiReferencingAnExternalSchema(exampleText = "\"hello\"")

            val result = api.checkAgainstRules(rule)

            assertThat(result).isCompliant()
        }

        // An OpenAPI 3.1 specification whose response schema is an external `$ref`, parsed as services parse theirs (fully resolved), so the rule sees the resolved schema, not the reference.
        private fun parsedApiReferencingAnExternalSchema(exampleText: String): OpenAPI {

            val directory = Files.createTempDirectory("openapi-external-schema")
            directory.resolve("Greeting.json").writeText("""{ "${'$'}schema": "https://json-schema.org/draft/2020-12/schema", "type": "object", "additionalProperties": false, "required": ["text"], "properties": { "text": { "type": "string" } } }""")
            val specification = directory.resolve("api.yaml")
            specification.writeText(
                """
                openapi: 3.1.0
                info:
                  title: Greetings
                  version: 1.0.0
                paths:
                  /greetings:
                    get:
                      responses:
                        "200":
                          description: A greeting.
                          content:
                            application/json:
                              schema:
                                ${'$'}ref: './Greeting.json'
                              example: { "text": $exampleText }
                """.trimIndent()
            )
            return try {
                OpenApiReader.parse(specification.toString())
            } finally {
                directory.toFile().deleteRecursively()
            }
        }

        private fun apiWithHeaderParameter(examples: Map<String, Example>) = buildOpenApi {
            path("/things") {
                get {
                    parameters = listOf(Parameter().name("x-code").`in`("header").schema(SwaggerJsonSchema().types(setOf("string")).maxLength(3)).examples(examples))
                    responses {
                        status(200) {
                            description("Found")
                        }
                    }
                }
            }
        }

        private fun apiWithResponseMediaType(mediaTypeName: String = "application/json", customize: io.swagger.v3.oas.models.media.MediaType.() -> Unit) = buildOpenApi {
            path("/things") {
                get {
                    responses {
                        status(200) {
                            description("Found")
                            content {
                                mediaTypes {
                                    add(mediaTypeName, customize)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}