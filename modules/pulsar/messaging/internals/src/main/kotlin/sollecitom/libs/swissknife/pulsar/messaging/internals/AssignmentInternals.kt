package sollecitom.libs.swissknife.pulsar.messaging.internals

import org.apache.pulsar.client.api.v5.StreamConsumer
import org.apache.pulsar.common.scalable.HashRange
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures
import java.lang.reflect.Field
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * A segment a Stream consumer is assigned: its [id], and whether it holds it [whole]. A consumer that holds only some of a segment's key buckets, which a broker without one entry
 * bucket per segment gives once consumers outnumber segments, consumes it by key, and doesn't hold it whole. Equal when both are.
 */
class AssignedSegment(val id: Long, val whole: Boolean) {

    override fun equals(other: Any?) = this === other || other is AssignedSegment && id == other.id && whole == other.whole

    override fun hashCode() = 31 * id.hashCode() + whole.hashCode()

    override fun toString() = "AssignedSegment(id=$id, whole=$whole)"
}

/**
 * What v5 holds a segment with: the segment consumer it reads, or drains, the segment through. Compared by identity, which tells a release that finished from a segment assigned
 * again before its release finished.
 */
class SegmentHolder internal constructor(val segment: Long, internal val consumer: Any) {

    override fun toString() = "SegmentHolder(segment=$segment)"
}

/**
 * Which segments a Stream consumer holds, and when it has let one go. v5 keeps both inside, with no public API (apache/pulsar#29939): `ScalableConsumerClient`'s package-private
 * assignment listener, which the Stream consumer sets to itself once it has subscribed, and the Stream consumer's private maps of segment consumers, `segmentConsumers` and
 * `drainingConsumers`. Resolved once, before any subscribe attempt, so a Pulsar build without them fails the consumer's start.
 */
class AssignmentWatching private constructor(private val handles: AssignmentHandles) {

    /**
     * Installs, on the subscribed [consumer], a proxy over v5's own assignment listener: it delegates every call to v5's listener first, then, for each assignment change, calls
     * [changed], which reads the new set with [AssignmentWatch.current]. If v5's listener throws, [broken] gets the failure, which is rethrown as v5's listener threw it; if
     * [changed] fails, [broken] gets that failure, and v5 sees nothing. Either way the caller can no longer trust what it reports. Refused when the consumer isn't the class whose
     * internals were resolved, or v5 hasn't set its listener.
     */
    fun install(consumer: StreamConsumer<*>, changed: () -> Unit, broken: (Throwable) -> Unit): Reached<AssignmentWatch> = reaching {
        check(handles.streamConsumerClass.isInstance(consumer)) { "The subscribed Stream consumer is a ${consumer.javaClass.name}, not the class whose assignment internals were resolved" }
        val session = checkNotNull(handles.session.get(consumer)) { "The Stream consumer has no assignment session" }
        val delegate = checkNotNull(handles.listener.get(session)) { "v5 has set no assignment listener on the Stream consumer's session" }
        handles.setListener.invoke(session, assignmentReportingProxy(handles.listenerInterface, handles.onAssignmentChange, delegate, changed, broken))
        ReflectiveAssignmentWatch(handles, consumer, session)
    }

    companion object {

        /** Resolves every class, field and method the watch uses. */
        fun resolve(): Reached<AssignmentWatching> = reaching { AssignmentWatching(AssignmentHandles.resolve()) }
    }
}

/**
 * Marks implementing an interface of this module outside it: the only implementation that reaches Pulsar is this module's own, so another is a test double, and implementing
 * one says so.
 */
@RequiresOptIn(message = "Only this module's implementation reaches Pulsar's internals; implement it elsewhere only as a test double", level = RequiresOptIn.Level.ERROR)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
annotation class ImplementsPulsarInternals

/** The installed watch over one subscribed Stream consumer. Thread-safe: it only reads v5's state. An interface so what reports through it can be tested without a broker. */
@SubclassOptInRequired(ImplementsPulsarInternals::class)
interface AssignmentWatch {

    /** The segments v5 has recorded as this consumer's now. */
    fun current(): Reached<List<AssignedSegment>>

    /**
     * What v5 holds [segment] with now: the segment consumer it still reads it through, or the one it's draining. Null when it holds none. Read in the order v5 moves a consumer
     * between them (into draining, then out of reading), so a consumer moving between the two is never missed.
     */
    fun holder(segment: Long): Reached<SegmentHolder?>

    /** Whether v5 has closed [holder]: it's no longer among the segment consumers it reads through or drains. */
    fun released(holder: SegmentHolder): Reached<Boolean>

    /** Whether v5 still reads [holder]'s segment through it, rather than draining it: the segment was assigned again before v5 began releasing it. */
    fun stillReading(holder: SegmentHolder): Reached<Boolean>
}

@OptIn(ImplementsPulsarInternals::class)
private class ReflectiveAssignmentWatch(private val handles: AssignmentHandles, private val consumer: StreamConsumer<*>, private val session: Any) : AssignmentWatch {

    override fun current(): Reached<List<AssignedSegment>> = reaching {
        val segments = handles.currentAssignment.invoke(session) as List<*>
        segments.map { segment -> handles.assignedSegment(checkNotNull(segment) { "v5's assignment holds a null segment" }) }
    }

    override fun holder(segment: Long): Reached<SegmentHolder?> = reaching {
        val consumer = reading()[segment] ?: draining()[segment]
        consumer?.let { SegmentHolder(segment, it) }
    }

    override fun released(holder: SegmentHolder): Reached<Boolean> = reaching { reading()[holder.segment] !== holder.consumer && draining()[holder.segment] !== holder.consumer }

    override fun stillReading(holder: SegmentHolder): Reached<Boolean> = reaching { reading()[holder.segment] === holder.consumer }

    private fun reading(): Map<*, *> = handles.segmentConsumers.get(consumer) as Map<*, *>

    private fun draining(): Map<*, *> = handles.drainingConsumers.get(consumer) as Map<*, *>
}

/*
 * The proxy over v5's package-private listener interface. Its rules: it answers equals, hashCode and toString itself, by identity, and never delegates them; it delegates every
 * other call to v5's listener first, reading a null argument array as no arguments, and unwrapping what the listener throws so v5 sees what it would have seen without the proxy;
 * and it reports only after the reported method, in a try/finally, so a report that fails, even fatally, still marks the watch broken.
 */
internal fun assignmentReportingProxy(listenerInterface: Class<*>, reportedMethod: Method, delegate: Any, changed: () -> Unit, broken: (Throwable) -> Unit): Any {

    return Proxy.newProxyInstance(listenerInterface.classLoader, arrayOf(listenerInterface), AssignmentReporting(reportedMethod, delegate, changed, broken))
}

private class AssignmentReporting(private val reportedMethod: Method, private val delegate: Any, private val changed: () -> Unit, private val broken: (Throwable) -> Unit) : InvocationHandler {

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {

        val arguments: Array<out Any?> = args ?: emptyArray()
        return when {
            method.isObjectMethod("equals", Any::class.java) -> proxy === arguments[0]
            method.isObjectMethod("hashCode") -> System.identityHashCode(proxy)
            method.isObjectMethod("toString") -> "Assignment reporting over $delegate"
            method == reportedMethod -> delegated(reportedMethod, arguments).also { report() }
            else -> delegated(method.apply { isAccessible = true }, arguments)
        }
    }

    private fun delegated(method: Method, arguments: Array<out Any?>): Any? = try {
        method.invoke(delegate, *arguments)
    } catch (failure: InvocationTargetException) {
        throw failure.targetException.also(broken)
    } catch (failure: ReflectiveOperationException) {
        throw failure.also(broken)
    }

    private fun report() {

        var reported = false
        try {
            catchingFailures { changed() }.onFailure(broken)
            reported = true
        } finally {
            if (!reported) broken(IllegalStateException("A fatal failure stopped the assignment report"))
        }
    }

    private fun Method.isObjectMethod(name: String, vararg parameterTypes: Class<*>) = this.name == name && this.parameterTypes.contentEquals(parameterTypes)
}

/* Every class, field and method the watch reaches, resolved at once. */
internal class AssignmentHandles private constructor(
    val streamConsumerClass: Class<*>,
    val session: Field,
    val segmentConsumers: Field,
    val drainingConsumers: Field,
    val listener: Field,
    val listenerInterface: Class<*>,
    val setListener: Method,
    val currentAssignment: Method,
    val onAssignmentChange: Method,
    private val segmentId: Method,
    private val ownedBucketRanges: Method,
) {

    // v5 consumes a segment by key, through Key_Shared on the bucket ranges it's given, exactly when its assignment carries ranges; with none it holds the segment whole. The
    // assignment never carries the segment's bucket count (its entryBucketSplits are always empty there), so having ranges at all is the only sign of a share.
    fun assignedSegment(segment: Any): AssignedSegment {

        val id = segmentId.invoke(segment) as Long
        val ranges = (ownedBucketRanges.invoke(segment) as List<*>).map { it as HashRange }
        return AssignedSegment(id = id, whole = ranges.isEmpty())
    }

    companion object {

        fun resolve(): AssignmentHandles {

            val streamConsumerClass = Class.forName(STREAM_CONSUMER_CLASS)
            val sessionClass = Class.forName(SESSION_CLASS)
            val listenerInterface = Class.forName(LISTENER_INTERFACE)
            val segmentClass = Class.forName(SEGMENT_CLASS)
            return AssignmentHandles(
                streamConsumerClass = streamConsumerClass,
                session = streamConsumerClass.accessibleField(SESSION_FIELD),
                segmentConsumers = streamConsumerClass.accessibleField(SEGMENT_CONSUMERS_FIELD),
                drainingConsumers = streamConsumerClass.accessibleField(DRAINING_CONSUMERS_FIELD),
                listener = sessionClass.accessibleField(LISTENER_FIELD),
                listenerInterface = listenerInterface,
                setListener = sessionClass.accessibleMethod(SET_LISTENER, listenerInterface),
                currentAssignment = sessionClass.accessibleMethod(CURRENT_ASSIGNMENT),
                onAssignmentChange = listenerInterface.accessibleMethod(ON_ASSIGNMENT_CHANGE, List::class.java, List::class.java),
                segmentId = segmentClass.accessibleMethod(SEGMENT_ID),
                ownedBucketRanges = segmentClass.accessibleMethod(OWNED_BUCKET_RANGES),
            )
        }

        private fun Class<*>.accessibleField(name: String): Field = getDeclaredField(name).apply { isAccessible = true }

        private fun Class<*>.accessibleMethod(name: String, vararg parameterTypes: Class<*>): Method = getDeclaredMethod(name, *parameterTypes).apply { isAccessible = true }

        private const val STREAM_CONSUMER_CLASS = "org.apache.pulsar.client.impl.v5.ScalableStreamConsumer"
        private const val SESSION_CLASS = "org.apache.pulsar.client.impl.v5.ScalableConsumerClient"
        private const val LISTENER_INTERFACE = "org.apache.pulsar.client.impl.v5.ScalableConsumerClient\$AssignmentChangeListener"
        private const val SEGMENT_CLASS = "org.apache.pulsar.client.impl.v5.SegmentRouter\$ActiveSegment"
        private const val SESSION_FIELD = "session"
        private const val SEGMENT_CONSUMERS_FIELD = "segmentConsumers"
        private const val DRAINING_CONSUMERS_FIELD = "drainingConsumers"
        private const val LISTENER_FIELD = "listener"
        private const val SET_LISTENER = "setListener"
        private const val CURRENT_ASSIGNMENT = "currentAssignment"
        private const val ON_ASSIGNMENT_CHANGE = "onAssignmentChange"
        private const val SEGMENT_ID = "segmentId"
        private const val OWNED_BUCKET_RANGES = "ownedBucketRanges"
    }
}
