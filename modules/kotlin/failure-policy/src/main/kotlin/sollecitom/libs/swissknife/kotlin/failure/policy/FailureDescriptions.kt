package sollecitom.libs.swissknife.kotlin.failure.policy

/**
 * What this failure says about itself: its message, or its class name when it has none or a blank one.
 *
 * Reading the message runs the thrower's code, so anything that read throws, a stack overflow or an out-of-memory error included, gives the class name instead;
 * an interruption it throws is kept by setting this thread's flag again, since the thrower's code ran on this thread.
 * It never throws: it runs while a failure is already being handled or logged, where a second failure escaping would replace the first.
 *
 * The text is the thrower's own, unescaped and unbounded; whatever writes it escapes it for its medium. A read that never returns isn't contained.
 */
fun Throwable.description(): String = try {
    message?.takeUnless { it.isBlank() } ?: javaClass.name
} catch (failure: Throwable) {
    failure.keepInterruption()
    javaClass.name
}

/**
 * This failure's stack trace as text.
 *
 * If printing it throws (a recursing message, a chain of causes too deep to print), it gives the class name and this failure's own frames, read inside the same containment; if reading the frames throws too, the class name alone.
 * It never throws, and keeps an interruption, for the reasons [description] gives.
 *
 * The text is the thrower's own, unescaped and unbounded; whatever writes it escapes it for its medium. A read that never returns isn't contained.
 */
fun Throwable.stackTraceText(): String = try {
    stackTraceToString()
} catch (failure: Throwable) {
    failure.keepInterruption()
    ownFramesText()
}

// The frames are read through getStackTrace(), which a subclass can override, so they're read inside a containment too.
private fun Throwable.ownFramesText(): String = try {
    javaClass.name + stackTrace.joinToString(separator = "") { frame -> "\n\tat $frame" }
} catch (failure: Throwable) {
    failure.keepInterruption()
    javaClass.name
}
