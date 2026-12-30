package sollecitom.libs.swissknife.pulsar.messaging.internals

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.UndeclaredThrowableException
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CompletionException
import java.util.concurrent.ExecutionException

/** What reaching into Pulsar's internals gave: the [Applied] value, or why it was [Refused]. Never an exception. */
sealed interface Reached<out VALUE> {

    /** The internals were there, and gave [value]. */
    class Applied<out VALUE>(val value: VALUE) : Reached<VALUE>

    /** The internals weren't what this module was built against, or refused: [cause] says how. */
    class Refused(val cause: Throwable) : Reached<Nothing>
}

/*
 * The one catch shape for every call into Pulsar's internals. A field, method or class missing from the Pulsar build on the classpath is exactly the outcome being probed for, so a
 * LinkageError (NoSuchFieldError, NoClassDefFoundError) is a refusal here, the one named exception to the rule that linkage failures are fatal, and so is one a reflective call or a
 * future carries in the JDK's transport wrappers, which the failure policy counts as fatal like the error it carries. Reflection's own failures and anything else go through the
 * failure policy, which passes the runtime's other fatal failures on, wrapped or not.
 */
internal inline fun <VALUE> reaching(crossinline block: () -> VALUE): Reached<VALUE> = try {
    catchingFailures { block() }.fold(onSuccess = { Reached.Applied(it) }, onFailure = { Reached.Refused(it) })
} catch (failure: Throwable) {
    if (!failure.isMissingFromPulsarBuild) throw failure
    Reached.Refused(failure)
}

/*
 * Whether this is a LinkageError, or one carried only by the JDK's transport wrappers (a reflective call's InvocationTargetException, a proxy's UndeclaredThrowableException, a
 * future's ExecutionException or CompletionException). A chain that loops, or whose cause can't be read, isn't.
 */
internal val Throwable.isMissingFromPulsarBuild: Boolean
    get() {
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var current: Throwable? = this
        while (current != null && seen.add(current)) {
            if (current is LinkageError) return true
            if (!current.isTransportWrapper) return false
            val wrapper: Throwable = current
            current = catchingFailures { wrapper.cause }.getOrNull()
        }
        return false
    }

private val Throwable.isTransportWrapper: Boolean get() = this is InvocationTargetException || this is UndeclaredThrowableException || this is ExecutionException || this is CompletionException
