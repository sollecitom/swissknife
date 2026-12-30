package sollecitom.libs.swissknife.pulsar.utils.readiness

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.future.await
import org.apache.pulsar.client.api.v5.PulsarClient
import org.apache.pulsar.client.api.v5.PulsarClientException
import org.apache.pulsar.client.api.v5.schema.Schema
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.kotlin.failure.policy.exceptionsOnly
import sollecitom.libs.swissknife.kotlin.failure.policy.suspendCatchingFailures
import sollecitom.libs.swissknife.logger.core.loggable.Loggable
import sollecitom.libs.swissknife.pulsar.messaging.internals.Reached
import sollecitom.libs.swissknife.pulsar.messaging.internals.serviceUrl
import sollecitom.libs.swissknife.readiness.domain.ReadinessAware
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult

/**
 * A readiness check that reaches Pulsar by creating a producer on a tenant that doesn't exist: the broker answering that the topic isn't there means it's reachable and serving
 * scalable topics. A broker with scalable topics disabled fails it, naming the setting; any other failure fails it as unreachable, naming the broker URL the client connects to. A
 * producer created after all, because someone made that tenant, is closed again, and the check passes.
 */
class PulsarReadinessCheck(private val pulsar: PulsarClient, private val adapterName: Name = defaultAdapterName) : ReadinessAware {

    override val readinessCheckName get() = adapterName
    override val readinessCheck: suspend CoroutineScope.() -> ReadinessCheckResult get() = { check() }

    private suspend fun check(): ReadinessCheckResult {

        logger.debug { "Attempting to reach '${adapterName.value}' as part of a readiness check." }
        val attempt = suspendCatchingFailures { createAndCloseAProducerOnAMissingTenant() }.exceptionsOnly()
        val failure = attempt.exceptionOrNull() ?: return ReadinessCheckResult.Passed.also { logger.debug { "Reached '${adapterName.value}' as part of a readiness check." } }
        logger.debug(failure) { "Failed to reach '${adapterName.value}'" }
        return when {
            failure.isScalableTopicsDisabled() -> ReadinessCheckResult.Failed("'${adapterName.value}' doesn't serve scalable topics: the broker runs with scalableTopicsEnabled=false")
            else -> ReadinessCheckResult.Failed("failed to reach '${adapterName.value}'${brokerUrl()} as part of a readiness check")
        }
    }

    private suspend fun createAndCloseAProducerOnAMissingTenant() {

        val producer = try {
            pulsar.newProducer(Schema.bytes()).topic(MISSING_TOPIC).createAsync().await()
        } catch (_: PulsarClientException.NotFoundException) {
            return
        }
        producer.async().close().await()
    }

    // The URL is read from the client, so it's the one in use; if it can't be read, the failure is named without it.
    private fun brokerUrl(): String = when (val reached = pulsar.serviceUrl()) {
        is Reached.Applied -> " at ${reached.value}"
        is Reached.Refused -> ""
    }

    // v5 has no type for this refusal, so it's matched by the broker's message, which a test against a broker with the setting off pins.
    private fun Throwable.isScalableTopicsDisabled(): Boolean = generateSequence(this) { it.cause }.take(MAX_CAUSES).any { it.message?.contains(SCALABLE_TOPICS_DISABLED) == true }

    companion object : Loggable() {
        private const val MISSING_TOPIC = "topic://swissknife-readiness-missing/missing/missing"
        private const val SCALABLE_TOPICS_DISABLED = "does not support scalable topics"
        private const val MAX_CAUSES = 16
        val defaultAdapterName = "Apache Pulsar".let(::Name)
    }
}
