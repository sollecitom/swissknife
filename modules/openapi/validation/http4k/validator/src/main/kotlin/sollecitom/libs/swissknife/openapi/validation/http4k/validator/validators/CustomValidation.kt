package sollecitom.libs.swissknife.openapi.validation.http4k.validator.validators

import com.atlassian.oai.validator.report.ValidationReport

internal object CustomValidation {

    fun message(key: String, value: String): ValidationReport.Message = ValidationReport.Message.create(key, value).build()
}
