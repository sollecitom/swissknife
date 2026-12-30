package sollecitom.libs.swissknife.kotlin.failure.policy

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.UndeclaredThrowableException
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CompletionException
import java.util.concurrent.ExecutionException

/**
 * Whether this is a failure no caller can handle, which the failure policy passes on so the process can halt: one of the runtime's own fatal failures ([VirtualMachineError], such as running out of memory or stack, and [LinkageError], a class that can't link),
 * or one of the JDK's transport wrappers ([CompletionException], [ExecutionException], [InvocationTargetException], [UndeclaredThrowableException]) whose cause is fatal, following those wrappers only.
 *
 * A transport wrapper only carries a failure across a boundary (a future, a reflective call, a proxy) and says nothing of its own, so a fatal failure it carries is still fatal.
 * No other cause makes a failure fatal: a library that contained a fatal failure and converted it into a failure of its own (org.json turns its own stack overflow into a `JSONException`) has decided it's contained.
 * A chain of wrappers that loops back on itself isn't fatal. Reading a wrapper's cause runs the thrower's code, so a read that fails ends the walk there, unless what it throws is fatal itself, which passes on.
 */
val Throwable.isFatal: Boolean
    get() {
        if (isFatalItself) return true
        if (!isTransportWrapper) return false
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>()).apply { add(this@isFatal) }
        var carried = readableCause()
        while (carried != null && seen.add(carried)) {
            if (carried.isFatalItself) return true
            if (!carried.isTransportWrapper) return false
            carried = carried.readableCause()
        }
        return false
    }

// The runtime's own fatal failures: running out of memory or stack, and classes that can't link.
private val Throwable.isFatalItself: Boolean get() = this is VirtualMachineError || this is LinkageError

private val Throwable.isTransportWrapper: Boolean get() = this is CompletionException || this is ExecutionException || this is InvocationTargetException || this is UndeclaredThrowableException

private fun Throwable.readableCause(): Throwable? = try {
    cause
} catch (unreadable: Throwable) {
    if (unreadable.isFatalItself) throw unreadable
    null
}
