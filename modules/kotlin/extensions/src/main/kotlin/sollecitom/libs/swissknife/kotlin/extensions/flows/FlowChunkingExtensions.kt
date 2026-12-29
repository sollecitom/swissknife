package sollecitom.libs.swissknife.kotlin.extensions.flows

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.onSuccess
import kotlinx.coroutines.channels.produce
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.selects.select
import kotlin.time.Duration

/** Batches flow emissions into lists of at most [maxChunkSize] elements. */
fun <ELEMENT> Flow<ELEMENT>.chunk(maxChunkSize: Int): Flow<List<ELEMENT>> = chunkUntilPrivate(null, null, maxChunkSize)

/** Batches flow emissions while the predicate returns true; flushes the chunk when it returns false. */
fun <ELEMENT> Flow<ELEMENT>.chunkWhile(aggregateWhile: (index: Int, rawChunk: List<ELEMENT>) -> Boolean): Flow<List<ELEMENT>> = chunkUntil(aggregateUntil = aggregateWhile.toUntilPredicate())

/** Batches flow emissions until the predicate returns true, then flushes the chunk. */
fun <ELEMENT> Flow<ELEMENT>.chunkUntil(aggregateUntil: (index: Int, rawChunk: List<ELEMENT>) -> Boolean): Flow<List<ELEMENT>> = chunkUntilPrivate(maxChunkingPeriod = null, aggregateUntil = aggregateUntil)

/** Batches flow emissions by size or time, whichever comes first. */
fun <ELEMENT> Flow<ELEMENT>.chunk(maxChunkSize: Int, maxChunkingPeriod: Duration): Flow<List<ELEMENT>> = chunkUntilPrivate(maxChunkingPeriod, null, maxChunkSize)

/** Batches flow emissions by time, flushing every [maxChunkingPeriod]. */
fun <ELEMENT> Flow<ELEMENT>.chunk(maxChunkingPeriod: Duration): Flow<List<ELEMENT>> = chunkUntilPrivate(aggregateUntil = null, maxChunkingPeriod = maxChunkingPeriod)

fun <ELEMENT> Flow<ELEMENT>.chunkWhile(aggregateWhile: (index: Int, rawChunk: List<ELEMENT>) -> Boolean, maxChunkingPeriod: Duration): Flow<List<ELEMENT>> = chunkUntil(aggregateUntil = aggregateWhile.toUntilPredicate(), maxChunkingPeriod = maxChunkingPeriod)

fun <ELEMENT> Flow<ELEMENT>.chunkUntil(aggregateUntil: (index: Int, rawChunk: List<ELEMENT>) -> Boolean, maxChunkingPeriod: Duration): Flow<List<ELEMENT>> = chunkUntilPrivate(aggregateUntil = aggregateUntil, maxChunkingPeriod = maxChunkingPeriod)

private fun <ELEMENT> Flow<ELEMENT>.chunkUntilPrivate(maxChunkingPeriod: Duration?, aggregateUntil: ((index: Int, rawChunk: List<ELEMENT>) -> Boolean)?, sizeLimit: Int? = null): Flow<List<ELEMENT>> = flow {
    require(sizeLimit == null || sizeLimit > 0)
    require(maxChunkingPeriod == null || maxChunkingPeriod.isPositive())

    coroutineScope {
        val values = buffer(Channel.RENDEZVOUS).produceIn(this)
        val periodEnds = maxChunkingPeriod?.let { period ->
            produce {
                while (true) {
                    delay(period)
                    send(Unit)
                }
            }
        }
        val chunk = mutableListOf<ELEMENT>()
        var index = 0
        var isUpstreamComplete = false
        while (!isUpstreamComplete) {
            select {
                values.onReceiveCatching { received ->
                    received.exceptionOrNull()?.let { throw it }
                    received.onSuccess { value ->
                        if (aggregateUntil != null && aggregateUntil(index, chunk)) {
                            emitAndClear(chunk)
                        }
                        chunk += value
                        if (chunk.size == sizeLimit) emitAndClear(chunk)
                        index++
                    }
                    isUpstreamComplete = received.isClosed
                }
                if (periodEnds != null) {
                    periodEnds.onReceive { emitAndClear(chunk) }
                }
            }
        }
        periodEnds?.cancel()
        if (sizeLimit == null || chunk.isNotEmpty()) emitAndClear(chunk)
    }
}

private suspend fun <ELEMENT> FlowCollector<List<ELEMENT>>.emitAndClear(chunk: MutableList<ELEMENT>) {
    emit(chunk.toList())
    chunk.clear()
}

private fun <ELEMENT> ((Int, List<ELEMENT>) -> Boolean).toUntilPredicate(): ((Int, List<ELEMENT>) -> Boolean) = { index, rawChunk -> !invoke(index, rawChunk) }