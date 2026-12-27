package sollecitom.libs.swissknife.service.domain

/** A service made of modules. Module factories extend it, so they're offered where a service declares its modules. */
interface ModuleHost {

    val modules: Set<ServiceModule>

    companion object
}
