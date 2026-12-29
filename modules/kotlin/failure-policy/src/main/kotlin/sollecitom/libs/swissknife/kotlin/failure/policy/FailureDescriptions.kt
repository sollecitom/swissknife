package sollecitom.libs.swissknife.kotlin.failure.policy

/**
 * What this failure says about itself: its message, or its class name when it has none.
 *
 * Reading the message runs the thrower's code, so anything that read throws, a stack overflow or an out-of-memory error included, gives the class name instead.
 * It never throws: it runs while a failure is already being handled or logged, where a second failure escaping would replace the first.
 */
fun Throwable.description(): String = try {
    message?.takeUnless { it.isBlank() } ?: javaClass.name
} catch (_: Throwable) {
    javaClass.name
}

/**
 * This failure's stack trace as text.
 *
 * If printing it throws (a recursing message, a chain of causes too deep to print), it gives the class name and this failure's own frames, read inside the same containment; if reading the frames throws too, the class name alone.
 * It never throws, for the reason [description] gives.
 */
fun Throwable.stackTraceText(): String = try {
    stackTraceToString()
} catch (_: Throwable) {
    ownFramesText()
}

// The frames are read through getStackTrace(), which a subclass can override, so they're read inside a containment too.
private fun Throwable.ownFramesText(): String = try {
    javaClass.name + stackTrace.joinToString(separator = "") { frame -> "\n\tat $frame" }
} catch (_: Throwable) {
    javaClass.name
}
