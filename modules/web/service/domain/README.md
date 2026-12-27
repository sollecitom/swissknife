# Web Service Domain

Web service abstractions: `WebService`, what a caller of a service sees (a startable, stoppable service with an HTTP interface; each service offers a factory on its companion returning it), `WebInterface` for its network coordinates, and the `WithWebInterface` composition trait. A service made of modules also implements `ModuleHost` (service-domain) privately: callers never see its modules.
