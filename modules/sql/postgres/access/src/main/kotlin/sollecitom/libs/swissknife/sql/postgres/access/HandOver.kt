package sollecitom.libs.swissknife.sql.postgres.access

import java.util.concurrent.atomic.AtomicReference

/*
 * The one hand-over protocol for a resource a blocking task produces for a caller that may leave first (code-style rule 48).
 * Both sides swap through one atomic slot with getAndSet, so exactly one of them sees the other's value:
 * 1. the task puts the resource; if it gets the abandoned mark back, the caller has left, and the task closes the resource itself;
 * 2. the caller, once the task has put it, takes it;
 * 3. a caller leaving (cancelled, or past its deadline) abandons the slot; if it gets a resource back, it releases it.
 */
internal class HandOver<RESOURCE : Any> {

    private val slot = AtomicReference<Any>(EMPTY)

    /** Puts [resource] in the slot for the caller, returning false if the caller had already left, when the task must close it. */
    fun put(resource: RESOURCE): Boolean = slot.getAndSet(resource) !== ABANDONED

    /** The resource the task put, once it has put it. */
    fun take(): RESOURCE {

        val taken = slot.getAndSet(TAKEN)
        check(taken !== EMPTY && taken !== TAKEN && taken !== ABANDONED) { "nothing to take from the hand-over slot" }
        @Suppress("UNCHECKED_CAST")
        return taken as RESOURCE
    }

    /** Marks the caller as gone, returning the resource if the task had already put it, for the caller to release. */
    fun abandon(): RESOURCE? {

        val previous = slot.getAndSet(ABANDONED)
        @Suppress("UNCHECKED_CAST")
        return if (previous === EMPTY || previous === TAKEN || previous === ABANDONED) null else previous as RESOURCE
    }

    private companion object {
        val EMPTY = Any()
        val TAKEN = Any()
        val ABANDONED = Any()
    }
}
