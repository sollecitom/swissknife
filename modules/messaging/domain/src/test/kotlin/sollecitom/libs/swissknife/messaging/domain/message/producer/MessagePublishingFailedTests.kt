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

    @Test
    fun `the failure says which topic, what went wrong and whether the message may have been published`() {

        val topic = Topic.persistent(Name("orders"))
        val cause = IllegalStateException("broker said no")

        val failure = MessagePublishingFailed(topic = topic, problem = Problem.Unavailable.Timeout, effect = Effect.MayHaveBeenPublished, cause = cause)

        assertThat(failure.cause).isEqualTo(cause)
        assertThat(failure.message).isNotNull().contains(topic.fullName.value)
        assertThat(failure.message).isNotNull().contains("Timeout")
        assertThat(failure.message).isNotNull().contains("may have been published")
    }
}
