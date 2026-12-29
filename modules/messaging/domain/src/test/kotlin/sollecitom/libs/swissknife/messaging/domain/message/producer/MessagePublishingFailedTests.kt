package sollecitom.libs.swissknife.messaging.domain.message.producer

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Effect
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessagePublishingFailed.Problem
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS

@TestInstance(PER_CLASS)
class MessagePublishingFailedTests {

    private val topic = Topic.persistent(Name("orders"))

    @Test
    fun `the failure says which topic, what went wrong and whether the message may have been published`() {

        val cause = IllegalStateException("broker said no")

        val failure = MessagePublishingFailed.unavailable(topic = topic, reason = Problem.Unavailable.Timeout, effect = Effect.MayHaveBeenPublished, cause = cause)

        assertThat(failure.cause).isEqualTo(cause)
        assertThat(failure.message).isNotNull().contains(topic.fullName.value)
        assertThat(failure.message).isNotNull().contains("Timeout")
        assertThat(failure.message).isNotNull().contains("may have been published")
    }

    @Test
    fun `a refusal is never published`() {

        val failure = MessagePublishingFailed.refused(topic = topic, reason = Problem.Refused.TooLarge, cause = IllegalArgumentException("too large"))

        assertThat(failure.problem).isEqualTo(Problem.Refused.TooLarge)
        assertThat(failure.effect).isEqualTo(Effect.NotPublished)
    }
}
