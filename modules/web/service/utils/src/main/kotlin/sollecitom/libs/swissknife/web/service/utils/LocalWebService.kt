package sollecitom.libs.swissknife.web.service.utils

import org.http4k.core.Request
import org.http4k.core.Response
import sollecitom.libs.swissknife.core.domain.lifecycle.Startable
import sollecitom.libs.swissknife.core.domain.lifecycle.Stoppable
import sollecitom.libs.swissknife.core.domain.networking.RequestedPort
import sollecitom.libs.swissknife.web.api.utils.api.HttpApi
import sollecitom.libs.swissknife.web.service.domain.WebInterface
import sollecitom.libs.swissknife.web.service.domain.WithWebInterface

class LocalWebService(requestedPort: RequestedPort, handler: (Request) -> Response) : WithWebInterface, Startable, Stoppable {

    private val api = HttpApi(handler, requestedPort)
    override val webInterface by lazy { WebInterface.local(port = api.port) }

    override suspend fun start() {

        api.start()
    }

    override suspend fun stop() {

        api.stop()
    }
}
