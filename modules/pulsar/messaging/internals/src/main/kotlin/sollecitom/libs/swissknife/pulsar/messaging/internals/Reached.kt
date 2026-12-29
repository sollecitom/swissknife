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
 * LinkageError (NoSuchFieldError, NoClassDefFoundError) is a refusal here, the one named exception to the rule that linkage failures are fatal. Reflection's own failures and anything
 * else go through the failure policy, which passes the runtime's fatal failures on.
 */
internal inline fun <VALUE> reaching(crossinline block: () -> VALUE): Reached<VALUE> = try {
    catchingFailures { block() }.fold(onSuccess = { Reached.Applied(it) }, onFailure = { Reached.Refused(it) })
} catch (missing: LinkageError) {
    Reached.Refused(missing)
}
