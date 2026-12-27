# Logger Test Utils

Capturing what a logger logs, safely in tests running in parallel: `withCapturedLogs(loggerName) { … }` and `withCapturedLogsOf(loggable) { … }` run a block and give back its result with the entries the logger logged meanwhile, from any thread. The first capture puts a listener in front of the logger factory's logging function, once, so entries still reach the output and nothing ever needs restoring. Each capture sees only its own logger's entries; two captures of the same logger at the same time both see its entries. `hasMessagesContaining(…)` asserts the captured messages, each naming its fact.

Code that replaces the factory's logging function afterwards, instead of wrapping it, disconnects the captures.
