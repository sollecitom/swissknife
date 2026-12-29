package sollecitom.libs.swissknife.resource.utils

import java.io.InputStream
import java.net.MalformedURLException
import java.net.URI
import java.net.URL
import java.nio.file.Path
import kotlin.io.path.absolutePathString
import kotlin.io.path.toPath

/** Loads resources by URL or classpath name. Resources packaged inside a jar have no file-system [Path]: read them with [openAsStream] or [readAsText]. */
object ResourceLoader {

    /** Only for resources on the file system; fails for resources inside a jar. */
    fun resolveAbsolutePath(resourceName: String): String = resolvePath(resourceName).absolutePathString()

    fun openAsStream(resourceName: String): InputStream = resolve(resourceName).openStream()

    /** Only for resources on the file system; fails for resources inside a jar. */
    fun resolvePath(resourceName: String): Path = resolve(resourceName).let { url ->
        require(url.protocol == "file") { "Resource $resourceName is not on the file system ($url), so it has no Path: use openAsStream or readAsText instead." }
        url.toURI().toPath()
    }

    fun readAsText(resourceName: String): String = resolve(resourceName).readText()

    fun resolve(resourceName: String): URL = requireNotNull(resolveOrNull(resourceName)) { "resource $resourceName not found." }

    /**
     * The URL of [resourceName], or null when it isn't on the classpath.
     *
     * A name in URL form is returned as its URL without checking that anything is there, as [resolve] does, so null always means “not on the classpath”.
     */
    fun resolveOrNull(resourceName: String): URL? = try {
        URI.create(resourceName).toURL()
    } catch (_: IllegalArgumentException) {
        classpathResourceOrNull(resourceName)
    } catch (_: MalformedURLException) {
        classpathResourceOrNull(resourceName)
    }

    // The thread's context class loader comes first, so the running application's resources are found wherever this library was loaded from.
    private fun classpathResourceOrNull(resourceName: String): URL? {

        val classLoader = Thread.currentThread().contextClassLoader ?: ResourceLoader::class.java.classLoader
        return classLoader.getResource(resourceName)
    }
}
