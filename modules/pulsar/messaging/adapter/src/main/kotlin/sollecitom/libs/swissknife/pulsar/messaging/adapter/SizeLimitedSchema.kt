package sollecitom.libs.swissknife.pulsar.messaging.adapter

import org.apache.pulsar.client.api.v5.schema.Schema
import org.apache.pulsar.client.api.v5.schema.SchemaInfo
import java.nio.ByteBuffer

/*
 * Every producer's schema, refusing a value that encodes to more than the client's message size limit, before compression and whatever the customiser sets. The client's consumers
 * accept at least that limit, so nothing our producers write is a message our consumers can't read. The refusal is a ValueTooLarge, which the producer reads as too large, never published.
 */
internal class SizeLimitedSchema<VALUE>(private val delegate: Schema<VALUE>, private val limit: Long) : Schema<VALUE> {

    override fun encode(message: VALUE): ByteArray = delegate.encode(message).also { if (it.size > limit) throw ValueTooLarge(size = it.size, limit = limit) }

    override fun decode(bytes: ByteArray): VALUE = delegate.decode(bytes)

    override fun decode(bytes: ByteArray, schemaVersion: ByteArray?): VALUE = delegate.decode(bytes, schemaVersion)

    override fun decode(data: ByteBuffer): VALUE = delegate.decode(data)

    override fun schemaInfo(): SchemaInfo = delegate.schemaInfo()
}

/* A value our producer refused for its size: [size] bytes encoded, over the client's [limit]. */
internal class ValueTooLarge(size: Int, limit: Long) : RuntimeException("A value encoded to $size bytes, over this client's message size limit of $limit bytes")
