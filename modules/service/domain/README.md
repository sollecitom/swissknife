# Service Domain

Service identity and lifecycle: `ServiceInfo` (instance ID + name), the `ServiceModule` interface combining Startable/Stoppable with a name, `ModuleHost` for services made of modules, and `start()`/`shutdown()` on a collection of modules.
