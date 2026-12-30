package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.all
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isInstanceOf
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.apache.pulsar.client.api.v5.schema.Schema
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.pulsar.test.utils.PulsarTestBrokerSettings
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.pulsar.test.utils.client
import sollecitom.libs.swissknife.pulsar.test.utils.ensureTopicExists
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import sollecitom.libs.swissknife.readiness.domain.ReadinessCheckResult
import sollecitom.libs.swissknife.test.utils.execution.utils.test
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/* The partition-assignment-aware consumer against a broker with Pulsar's default entry bucket budget, which shares a segment by key bucket once consumers outnumber segments. */
@TestInstance(PER_CLASS)
class PulsarPartitionAssignmentAwareSharedSegmentTests {

    private val pulsar = newPulsarContainer(brokerSettings = PulsarTestBrokerSettings.withDefaultBucketBudget).apply { start() }
    private val client = pulsar.client()
    private val admin = pulsar.admin()

    @Test
    fun `a consumer given only a share of a segment closes and fails readiness, naming the segment and the settings`() = test(timeout = 120.seconds) {

        val topic = Topic.scalable(Name(newName()), Topic.Namespace(Name(newName()), Name(newName()))).also { admin.ensureTopicExists(it, segmentsCount = 1) }
        val subscription = Name(newName())
        val first = client.newPartitionAssignmentAwareMessageConsumer(setOf(topic), consumerName = Name("b-${newName()}"), subscriptionName = subscription, schema = Schema.string())
        val second = client.newPartitionAssignmentAwareMessageConsumer(setOf(topic), consumerName = Name("a-${newName()}"), subscriptionName = subscription, schema = Schema.string())
        first.start()
        second.start()

        val readiness = withTimeout(60.seconds) {
            var result = first.check()
            while (result is ReadinessCheckResult.Passed) {
                delay(500)
                result = first.check()
            }
            result
        }
        first.stop()
        second.stop()

        assertThat(readiness).isInstanceOf<ReadinessCheckResult.Failed>().transform { it.reason }.all {
            contains("segment 0")
            contains("scalableTopicEntryBucketBudget=1")
        }
    }

    @AfterAll
    fun stopPulsar() {
        client.close()
        admin.close()
        pulsar.stop()
    }

    private fun newName() = UUID.randomUUID().toString()

    private suspend fun ReadinessAwareMessageConsumer<*>.check(): ReadinessCheckResult = coroutineScope { readinessCheck() }
}
