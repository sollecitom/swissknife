package sollecitom.libs.swissknife.nats.test.utils

import sollecitom.libs.swissknife.core.domain.networking.Port
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.LogMessageWaitStrategy
import org.testcontainers.utility.DockerImageName
import java.net.URI

class NatsContainer private constructor(imageName: DockerImageName) : GenericContainer<NatsContainer>(imageName) {

    constructor(version: String = DEFAULT_IMAGE_VERSION) : this(imageName(version))

    init {
        withExposedPorts(CLIENT_PORT, MANAGEMENT_PORT, ROUTING_PORT)
        withCommand("nats-server", ENABLE_JET_STREAM_SERVER_ARG)
        waitingFor(LogMessageWaitStrategy().withRegEx(SERVER_READINESS_LOG_MESSAGE))
    }

    val clientPort: Port by lazy { getMappedPort(CLIENT_PORT).let(::Port) }
    val managementPort: Port by lazy { getMappedPort(MANAGEMENT_PORT).let(::Port) }
    val routingPort: Port by lazy { getMappedPort(ROUTING_PORT).let(::Port) }
    val uri: URI by lazy { "nats://$host:${clientPort.value}".let(URI::create) }

    companion object {
        private const val IMAGE_NAME = "nats"
        private const val DEFAULT_IMAGE_VERSION = "2.15.4-alpine3.25"
        // The default version's image, so a tag pushed again can't change what tests run.
        private const val DEFAULT_IMAGE_DIGEST = "sha256:fa092d225d8f01cf6a2e8dd0cb51f2dc9457a4cabc47996c18eb1c0bd79aa523"

        const val CLIENT_PORT = 4222
        const val MANAGEMENT_PORT = 8222
        const val ROUTING_PORT = 6222

        private const val ENABLE_JET_STREAM_SERVER_ARG = "-js"
        private const val SERVER_READINESS_LOG_MESSAGE = ".*Server is ready.*"

        private fun imageName(version: String) = when (version) {
            DEFAULT_IMAGE_VERSION -> DockerImageName.parse("$IMAGE_NAME@$DEFAULT_IMAGE_DIGEST")
            else -> DockerImageName.parse("$IMAGE_NAME:$version")
        }
    }
}