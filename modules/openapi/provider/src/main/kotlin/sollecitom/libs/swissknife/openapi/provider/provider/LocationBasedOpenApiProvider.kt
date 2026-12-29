package sollecitom.libs.swissknife.openapi.provider.provider

import sollecitom.libs.swissknife.openapi.parser.OpenApiReader
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.parser.core.models.AuthorizationValue
import io.swagger.v3.parser.exception.ReadContentException
import io.swagger.v3.parser.util.ClasspathHelper
import io.swagger.v3.parser.util.RemoteUrl
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import sollecitom.libs.swissknife.kotlin.failure.policy.exceptionsOnly
import org.apache.commons.io.FileUtils
import org.apache.commons.io.IOUtils
import java.net.URI
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Paths
import java.util.*
import javax.net.ssl.SSLHandshakeException

class LocationBasedOpenApiProvider(private val openApiFileName: String) : OpenApiProvider {

    private val encoding = StandardCharsets.UTF_8.displayName()
    override val openApiLocation: String get() = openApiFileName
    override val openApi: OpenAPI get() = OpenApiReader.parse(openApiFileName)
    override val rawOpenApi: String by lazy { readContentFromLocation(openApiLocation, emptyList()) }

    private fun readContentFromLocation(location: String, auth: List<AuthorizationValue>): String {

        val adjustedLocation = location.replace("\\\\".toRegex(), "/")
        return catchingFailures { read(adjustedLocation, auth) }.exceptionsOnly().getOrElse { throw it.asReadContentException(adjustedLocation) }
    }

    private fun read(location: String, auth: List<AuthorizationValue>): String {

        if (location.lowercase(Locale.getDefault()).startsWith("http")) {
            return RemoteUrl.urlToString(location, auth)
        } else if (location.lowercase(Locale.getDefault()).startsWith("jar:")) {
            return URI(location).toURL().openStream().use { inputStream -> IOUtils.toString(inputStream, encoding) }
        } else {
            val fileScheme = "file:"
            val path = if (location.lowercase(Locale.getDefault()).startsWith(fileScheme)) Paths.get(URI.create(location)) else Paths.get(location)
            return if (Files.exists(path)) {
                FileUtils.readFileToString(path.toFile(), encoding)
            } else {
                ClasspathHelper.loadFileFromClasspath(location)
            }
        }
    }

    private fun Throwable.asReadContentException(location: String): ReadContentException = when (this) {
        is SSLHandshakeException -> ReadContentException("Unable to read location `$location` due to a SSL configuration error. It is possible that the server SSL certificate is invalid, self-signed, or has an untrusted Certificate Authority.", this)
        else -> ReadContentException("Unable to read location `$location`", this)
    }
}