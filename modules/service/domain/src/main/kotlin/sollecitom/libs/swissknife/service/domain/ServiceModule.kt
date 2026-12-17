package sollecitom.libs.swissknife.service.domain

import sollecitom.libs.swissknife.core.domain.lifecycle.Startable
import sollecitom.libs.swissknife.core.domain.lifecycle.Stoppable
import sollecitom.libs.swissknife.core.domain.text.Name

/** A named, startable/stoppable module within a service. */
interface ServiceModule : Startable, Stoppable {

    val name: Name

    companion object
}
