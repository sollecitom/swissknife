package sollecitom.libs.swissknife.kotlin.extensions.async

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.future.await
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CompletionStage
import kotlin.time.Duration

/** Awaits the first deferred result matching the [predicate], cancels the rest. Returns null if the collection is empty. */
suspend fun <VALUE> Collection<Deferred<VALUE>>.awaitAny(predicate: (VALUE) -> Boolean = { true }): VALUE? = if (isEmpty()) null else try {
    select {
        forEach { deferred ->
            deferred.onAwait { result ->
                if (predicate(result)) result
                else (this@awaitAny - deferred).awaitAny(predicate)
            }
        }
    }
} finally {
    filter { task -> task.isActive }.onEach { it.cancel() }.joinAll()
}

suspend fun <VALUE> Deferred<VALUE>.await(timeout: Duration): VALUE = withTimeout(timeout) { await() }

suspend fun <VALUE> CompletionStage<VALUE>.await(timeout: Duration): VALUE = withTimeout(timeout) { await() }

suspend fun Job.join(timeout: Duration) = withTimeout(timeout) { join() }

suspend fun Job.cancelAndJoin(timeout: Duration) = withTimeout(timeout) { cancelAndJoin() }