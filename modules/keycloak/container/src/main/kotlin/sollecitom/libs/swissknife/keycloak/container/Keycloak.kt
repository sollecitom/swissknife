package sollecitom.libs.swissknife.keycloak.container

import dasniko.testcontainers.keycloak.KeycloakContainer
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration

object Keycloak {

    internal const val NETWORK_ALIAS = "keycloak"
    private const val defaultImageName = "keycloak/keycloak"
    const val defaultAdminUsername = "admin"
    const val defaultAdminPassword = "admin"
    const val defaultImageVersion = "26.8.4"
    // The default version's image, so a tag pushed again can't change what tests run.
    private const val defaultImageDigest = "sha256:d6fa62cdbf02f731d58ecc23d26dc90d3696a7bd839d6452189ad19b454bb165"
    const val defaultInitialRamPercentage = 50
    const val defaultMaxRamPercentage = 75

    fun newContainer(version: String = defaultImageVersion, adminUsername: String = defaultAdminUsername, adminPassword: String = defaultAdminPassword, startupAttempts: Int = 10, startupTimeout: Duration = 2.minutes, initialRamPercentage: Int = defaultInitialRamPercentage, maxRamPercentage: Int = defaultMaxRamPercentage, customize: KeycloakContainer.() -> KeycloakContainer = { this }): KeycloakContainer {

        val keycloak = KeycloakContainer(imageName(version))
        keycloak.withAdminUsername(adminUsername)
        keycloak.withAdminPassword(adminPassword)
        keycloak.withStartupAttempts(startupAttempts)
        keycloak.withStartupTimeout(startupTimeout.toJavaDuration())
        keycloak.withRamPercentage(initialRamPercentage, maxRamPercentage)
        return keycloak.customize()
    }

    private fun imageName(version: String) = when (version) {
        defaultImageVersion -> "$defaultImageName@$defaultImageDigest"
        else -> "$defaultImageName:$version"
    }
}