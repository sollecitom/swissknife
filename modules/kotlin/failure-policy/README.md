# Kotlin Failure Policy

The one named failure policy every broad catch goes through: it passes the runtime's fatal failures and the caller's own cancellation on, and returns everything else as a failed `Result`. `catchingFailures` is the form for code on a thread of its own, `suspendCatchingFailures` the form for coroutine code, `suspendCatchingEverything` the last resort at the top of a long-running coroutine, `rethrowingAfter` the cleanup that runs after any failure before rethrowing it, `exceptionsOnly()` lets a `Result` keep only exceptions, rethrowing any other failure, `addSuppressedFailureOf` runs a step after a failure and suppresses whatever it throws onto that failure, and `description()` and `stackTraceText()` read a failure without ever throwing.

The text `description()` and `stackTraceText()` give is the thrower's own, unescaped and unbounded; whatever writes it escapes it for its medium. A read that never returns isn't contained.
