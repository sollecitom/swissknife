package sollecitom.libs.swissknife.kotlin.extensions.throwables

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Lazily traverses the causal chain, handling circular references. A failure seen before is recognised by identity, since a failure's equality is the thrower's own code.
 * Reading a cause runs the thrower's code too, so a read that fails ends the chain there; a fatal failure still passes on, as the failure policy decides, and an interruption the read throws sets this thread's flag again.
 */
val Throwable.causes: Sequence<Throwable>
    get() = sequence {
        val seenCauses = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var cause: Throwable? = readableCause()
        while (cause != null && cause !in seenCauses) {
            seenCauses += cause
            yield(cause)
            cause = cause.readableCause()
        }
    }

private fun Throwable.readableCause(): Throwable? = catchingFailures { cause }.getOrNull()
