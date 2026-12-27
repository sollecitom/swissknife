package sollecitom.libs.swissknife.web.service.domain

import sollecitom.libs.swissknife.core.domain.lifecycle.Startable
import sollecitom.libs.swissknife.core.domain.lifecycle.Stoppable
import sollecitom.libs.swissknife.service.domain.ModuleHost

/** A startable/stoppable service made of modules, exposing a web interface (main and health ports). */
interface WebService : WithWebInterface, ModuleHost, Startable, Stoppable
