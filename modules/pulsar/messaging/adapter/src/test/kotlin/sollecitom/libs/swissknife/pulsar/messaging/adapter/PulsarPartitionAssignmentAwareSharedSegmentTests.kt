package sollecitom.libs.swissknife.pulsar.messaging.adapter

import assertk.all
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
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

        val topic = Topic.scalable(Name(newName()), Topic.Namespace(Name(newName()), Name(newName()))).also { admin.ensureTopicExists(it, segmentsCount = 1, isAllowAutoUpdateSchema = true) }
        val subscription = Name(newName())
        val first = client.newPartitionAssignmentAwareMessageConsumer(setOf(topic), consumerName = Name("b-${newName()}"), subscriptionName = subscription, schema = Schema.string())
        val second = client.newPartitionAssignmentAwareMessageConsumer(setOf(topic), consumerName = Name("a-${newName()}"), subscriptionName = subscription, schema = Schema.string())
        first.start()
        second.start()

        val failed = withTimeoutOrNull(60.seconds) {
            var failing = listOf(first, second).firstOrNull { it.check() is ReadinessCheckResult.Failed }
            while (failing == null) {
                delay(500)
                failing = listOf(first, second).firstOrNull { it.check() is ReadinessCheckResult.Failed }
            }
            failing.check()
        }
        val layout = "segments ${admin.scalableTopics().getMetadata(topic.fullName.value).segments.values.map { "${it.segmentId}: buckets split at ${it.entryBucketSplits}" }}, subscription ${admin.scalableTopics().getStats(topic.fullName.value).subscriptions}"
        first.stop()
        second.stop()

        assertThat(failed, "the first consumer to fail readiness, with $layout").isNotNull().isInstanceOf<ReadinessCheckResult.Failed>().transform { it.reason }.all {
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
