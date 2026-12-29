package sollecitom.libs.swissknife.kotlin.extensions.throwables

import java.util.Collections
import java.util.IdentityHashMap

/** Lazily traverses the causal chain, handling circular references. A failure seen before is recognised by identity, since a failure's equality is the thrower's own code. */
val Throwable.causes: Sequence<Throwable>
    get() = sequence {
        val seenCauses = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var cause: Throwable? = cause
        while (cause != null && cause !in seenCauses) {
            seenCauses += cause
            yield(cause)
            cause = cause.cause
        }
    }
