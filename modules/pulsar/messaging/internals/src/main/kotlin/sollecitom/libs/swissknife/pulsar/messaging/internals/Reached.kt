package sollecitom.libs.swissknife.pulsar.messaging.internals

import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures

/** What reaching into Pulsar's internals gave: the [Applied] value, or why it was [Refused]. Never an exception. */
sealed interface Reached<out VALUE> {

    /** The internals were there, and gave [value]. */
    class Applied<out VALUE>(val value: VALUE) : Reached<VALUE>

    /** The internals weren't what this module was built against, or refused: [cause] says how. */
    class Refused(val cause: Throwable) : Reached<Nothing>
}

/*
 * The one catch shape for every call into Pulsar's internals. A field, method or class missing from the Pulsar build on the classpath is exactly the outcome being probed for, so a
 * LinkageError (NoSuchFieldError, NoClassDefFoundError) is a refusal here, the one named exception to the rule that linkage failures are fatal. The failure policy passes every
 * fatal failure on, and one a reflective call or a future carries in the JDK's transport wrappers it passes on unwrapped, with the wrapper suppressed onto it, so a refusal's cause
 * is the LinkageError itself. Reflection's own failures and anything else are refusals too, and the runtime's other fatal failures pass on, wrapped or not.
 */
internal inline fun <VALUE> reaching(crossinline block: () -> VALUE): Reached<VALUE> = try {
    catchingFailures { block() }.fold(onSuccess = { Reached.Applied(it) }, onFailure = { Reached.Refused(it) })
} catch (failure: Throwable) {
    if (failure !is LinkageError) throw failure
    Reached.Refused(failure)
}
