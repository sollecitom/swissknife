package sollecitom.libs.swissknife.kotlin.failure.policy

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.UndeclaredThrowableException
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CompletionException
import java.util.concurrent.ExecutionException

/**
 * Whether this is a failure no caller can handle, which the failure policy passes on so the process can halt: one of the runtime's own fatal failures ([VirtualMachineError], such as running out of memory or stack, and [LinkageError], a class that can't link),
 * or one of the JDK's transport wrappers ([CompletionException], [ExecutionException], [InvocationTargetException], [UndeclaredThrowableException]) carrying one, following those wrappers only. [fatalFailure] is the one it is or carries.
 *
 * A transport wrapper only carries a failure across a boundary (a future, a reflective call, a proxy) and says nothing of its own, so a fatal failure it carries is still fatal.
 * No other cause makes a failure fatal: a library that contained a fatal failure and converted it into a failure of its own (org.json turns its own stack overflow into a `JSONException`) has decided it's contained.
 * A chain of wrappers that loops back on itself isn't fatal. Reading a wrapper's cause runs the thrower's code, so a read that fails ends the walk there, unless what it throws is fatal itself, which passes on.
 */
val Throwable.isFatal: Boolean get() = fatalFailure != null

/**
 * The fatal failure this is, or that the JDK's transport wrappers around it carry, as [isFatal] defines it; null if this isn't fatal.
 * Where the policy passes a wrapped fatal failure on, it throws this one, with the wrappers suppressed onto it, so a catch of [Exception] further on can't swallow it, and whatever halts names the real cause.
 */
val Throwable.fatalFailure: Throwable?
    get() {
        if (isFatalItself) return this
        if (!isTransportWrapper) return null
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>()).apply { add(this@fatalFailure) }
        var carried = readableCause()
        while (carried != null && seen.add(carried)) {
            if (carried.isFatalItself) return carried
            if (!carried.isTransportWrapper) return null
            carried = carried.readableCause()
        }
        return null
    }

/** Throws the fatal failure this is or carries, with this added as suppressed when it's a wrapper (see [suppressWrapperOnto]); does nothing if this isn't fatal. */
internal fun Throwable.rethrowIfFatal() {

    val fatal = fatalFailure ?: return
    suppressWrapperOnto(fatal)
    throw fatal
}

// Binary API: consumers' inlined calls of suspendRethrowingAfter link to it, so renaming it or changing its signature breaks them.
/** The fatal failure this carries, with this added as suppressed (see [suppressWrapperOnto]), if this is a wrapper carrying one; otherwise this. */
@PublishedApi
internal fun Throwable.unwrappedIfCarryingAFatalFailure(): Throwable {

    val fatal = fatalFailure ?: return this
    suppressWrapperOnto(fatal)
    return fatal
}

// One wrapper is enough to show how the fatal failure travelled, and a failure can be shared (a failed future joined by many callers, each unwrapping it), so a fatal failure that already carries a suppressed failure gets no more: its suppressed list can't grow without bound.
private fun Throwable.suppressWrapperOnto(fatal: Throwable) {

    if (fatal === this) return
    fatal.addSuppressedIfItHasNone(this)
}

// Adds [other] to this failure's suppressed ones only if it has none yet, for a fatal failure, which can be shared: its suppressed list can't grow without bound.
// Throwable's own suppression methods lock the throwable itself, so this check and add are atomic against callers adding to the same failure at once.
internal fun Throwable.addSuppressedIfItHasNone(other: Throwable) {

    synchronized(this) {
        if (suppressed.isEmpty()) addSuppressed(other)
    }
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
