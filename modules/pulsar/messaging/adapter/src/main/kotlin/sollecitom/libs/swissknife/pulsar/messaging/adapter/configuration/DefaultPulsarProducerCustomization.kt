package sollecitom.libs.swissknife.pulsar.messaging.adapter.configuration

import org.apache.pulsar.client.api.v5.ProducerBuilder
import org.apache.pulsar.client.api.v5.config.BatchingPolicy
import org.apache.pulsar.client.api.v5.config.ChunkingPolicy
import org.apache.pulsar.client.api.v5.config.CompressionPolicy
import org.apache.pulsar.client.api.v5.config.CompressionType

/**
 * swissknife's producer defaults: no batching, ZLIB compression, and no chunking. Pulsar can lose a chunked value when its segment changes hands mid-value, so chunking is off; a
 * customiser may turn it back on, accepting that. A scalable topic routes keys by their Murmur3 hash, so there's no hashing scheme to choose.
 */
fun <VALUE> ProducerBuilder<VALUE>.defaultProducerCustomization(): ProducerBuilder<VALUE> {

    return batchingPolicy(BatchingPolicy.ofDisabled())
        .chunkingPolicy(ChunkingPolicy.ofDisabled())
        .compressionPolicy(CompressionPolicy.of(CompressionType.ZLIB))
}
