package sollecitom.libs.swissknife.messaging.domain.event.processing

import assertk.assertThat
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.domain.versioning.IntVersion
import sollecitom.libs.swissknife.core.test.utils.testProvider
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.correlation.core.domain.context.InvocationContext
import sollecitom.libs.swissknife.correlation.core.test.utils.context.unauthenticated
import sollecitom.libs.swissknife.ddd.domain.Event
import sollecitom.libs.swissknife.ddd.domain.Happening
import sollecitom.libs.swissknife.ddd.test.utils.create
import sollecitom.libs.swissknife.messaging.domain.message.ReceivedMessage
import sollecitom.libs.swissknife.messaging.test.utils.message.inMemorySpy
import sollecitom.libs.swissknife.kotlin.failure.policy.catchingFailures

@TestInstance(PER_CLASS)
class CompositeEventProcessingUtilsTests : Generators by Generators.testProvider {

    @Test
    fun `an error while processing propagates, so the message is not acknowledged`() {

        val message = ReceivedMessage.inMemorySpy(value = Event.Composite(data = TestData, metadata = Event.Metadata.create()))

        val result = with(InvocationContext.unauthenticated()) {
            catchingFailures { message.processAsCompositeEvent { _, _ -> throw IllegalStateException("broken") } }
        }

        assertThat(result).isFailure().isInstanceOf(IllegalStateException::class)
    }

    private data object TestData : Event.Data {

        override val type = Happening.Type(Name("test-data"), IntVersion(1))
    }
}
