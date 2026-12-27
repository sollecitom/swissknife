package sollecitom.libs.swissknife.web.service.domain

import sollecitom.libs.swissknife.core.domain.lifecycle.Startable
import sollecitom.libs.swissknife.core.domain.lifecycle.Stoppable

/**
 * A startable and stoppable service exposing a web interface (main and health ports).
 * It's all a caller of a service needs: a service's own capabilities, such as the modules it hosts, stay inside its implementation.
 * Each service offers a factory on this companion returning `WebService`.
 */
interface WebService : WithWebInterface, Startable, Stoppable {

    companion object
}
