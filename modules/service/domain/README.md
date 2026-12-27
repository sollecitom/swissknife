# Service Domain

Service identity and lifecycle: `ServiceInfo`, a service instance's identity (instance ID and name), which a service puts in scope by delegation and code takes as a context parameter, the `ServiceModule` interface combining Startable/Stoppable with a name, `ModuleHost` for services made of modules, and `start()`/`shutdown()` on a collection of modules: starting in order of name, and stopping in reverse order of name as steps of a `LifecycleManager.stopAll` shutdown.
