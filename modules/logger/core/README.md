# Logger Core

Custom logging framework: `Logger`, `LoggerFactory`, `Loggable` and `LoggableType`, a factory giving one logger per name to a class's companion object and to code asking for the logger of one of its instances (`forLoggable`) or of the class itself (`forClass`), with companion objects named after their class and anonymous objects after the class declaring them, `LogEntry`, `LoggingLevel`, `LoggingContext` with coroutine-aware MDC support, configurable appenders (PrintStream, functional), log entry formatting and filtering, and a trie-based longest-prefix-match level enabler.
