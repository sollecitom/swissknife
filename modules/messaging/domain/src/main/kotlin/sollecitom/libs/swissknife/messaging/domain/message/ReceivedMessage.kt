package sollecitom.libs.swissknife.messaging.domain.message

import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.utils.TimeGenerator
import sollecitom.libs.swissknife.core.utils.UniqueIdGenerator
import sollecitom.libs.swissknife.correlation.core.domain.context.InvocationContext
import sollecitom.libs.swissknife.correlation.logging.utils.withLoggingContext
import sollecitom.libs.swissknife.ddd.domain.Event
import sollecitom.libs.swissknife.ddd.domain.forkAndLogInvocationContext
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineStart.LAZY
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Instant

/** A message received from a messaging system, with an ID, publish timestamp, and acknowledgment support. */
interface ReceivedMessage<out VALUE> : Message<VALUE>, Comparable<ReceivedMessage<*>> {

    val id: Message.Id

    /** When the producer published the message, by the producer's clock. */
    val publishedAt: Instant
    val producerName: Name
    val topic: Topic get() = id.topic

    /** Where the messaging system's log appended the message, by the log's own clock, or null when the log doesn't record it. */
    val logEntry: LogEntry? get() = null

    /**
     * Acknowledges this message. Depending on the messaging system, it may also acknowledge every message received before it from the same topic, in the order they were
     * received, but never one not received yet, so acknowledge a message only once you're done with every earlier one. It returns once the acknowledgement is on its way, with no
     * receipt, so a message may still come again.
     */
    suspend fun acknowledge()

    /**
     * Processing this message failed for the [attempt]th time, with [failure], and it's tried again in [retryingIn]. The source it came from may show it, for example in its
     * health detail, so an instance stuck on one message is visible; by default nothing happens.
     */
    fun processingFailed(failure: Throwable, attempt: Int, retryingIn: Duration) {}

    /** Acknowledging this message failed for the [attempt]th time, with [failure], and it's tried again in [retryingIn]. As [processingFailed]; by default nothing happens. */
    fun acknowledgementFailed(failure: Throwable, attempt: Int, retryingIn: Duration) {}

    /**
     * Processing this message ended, however it ended, so whatever [processingFailed] or [acknowledgementFailed] showed is over. By default nothing happens. An implementation
     * wrapping another received message must forward all three, or a retry vanishes from its source's health.
     */
    fun processingEnded() {}

    override fun compareTo(other: ReceivedMessage<*>) = id.compareTo(other.id)

    companion object
}

@Suppress("UNCHECKED_CAST")
fun <VALUE, V : VALUE> ReceivedMessage<VALUE>.into(): ReceivedMessage<V> = this as ReceivedMessage<V>

fun ReceivedMessage<*>.forkContext(): Message.Context = context.fork(parentMessageId = id)

context(scope: CoroutineScope, ids: UniqueIdGenerator, time: TimeGenerator, loggable: Loggable)
fun <EVENT : Event> Flow<ReceivedMessage<EVENT>>.processWithForkedContext(start: CoroutineStart = LAZY, convertContext: (InvocationContext<*>) -> String, action: suspend context(InvocationContext<*>) (message: ReceivedMessage<EVENT>) -> Unit): Job = processWithForkedContext(scope, start, convertContext, action)

context(ids: UniqueIdGenerator, time: TimeGenerator, loggable: Loggable)
fun <EVENT : Event> Flow<ReceivedMessage<EVENT>>.processWithForkedContext(scope: CoroutineScope, start: CoroutineStart = LAZY, convertContext: (InvocationContext<*>) -> String, action: suspend context(InvocationContext<*>) (message: ReceivedMessage<EVENT>) -> Unit): Job = scope.launch(start = start) {
    onEach { message ->
        val invocationContext = message.value.forkAndLogInvocationContext()
        withLoggingContext(invocationContext, convertContext) {
            action(invocationContext, message)
        }
    }.collect()
}

val ReceivedMessage<*>.originatingMessageIdOrFallback get() = context.originatingMessageId ?: context.parentMessageId ?: id