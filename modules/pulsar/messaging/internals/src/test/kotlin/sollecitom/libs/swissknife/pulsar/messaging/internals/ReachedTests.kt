package sollecitom.libs.swissknife.pulsar.messaging.internals

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.isInstanceOf
import assertk.assertions.isSameInstanceAs
import assertk.assertions.prop
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CompletionException

/* What reaching into Pulsar's internals refuses and what it passes on: a probe that finds something missing is refused, however it's carried; the runtime's other fatal failures halt. */
@TestInstance(PER_CLASS)
class ReachedTests {

    @Test
    fun `a class missing from the Pulsar build is refused`() {

        val missing = NoClassDefFoundError("org/apache/pulsar/client/impl/v5/Moved")

        val reached = reaching { throw missing }

        assertThat(reached).isInstanceOf<Reached.Refused>().prop(Reached.Refused::cause).isSameInstanceAs(missing)
    }

    @Test
    fun `a reflective call whose target can't link is refused, not treated as fatal`() {

        val call = ReachedTests::class.java.getDeclaredMethod("failingToLink").apply { isAccessible = true }

        val reached = reaching { call.invoke(this) }

        assertThat(reached).isInstanceOf<Reached.Refused>().prop(Reached.Refused::cause).isInstanceOf<InvocationTargetException>()
    }

    @Test
    fun `a linkage failure a future carries through a reflective call is refused`() {

        val carried = CompletionException(InvocationTargetException(NoSuchFieldError("segmentConsumers")))

        val reached = reaching { throw carried }

        assertThat(reached).isInstanceOf<Reached.Refused>().prop(Reached.Refused::cause).isSameInstanceAs(carried)
    }

    @Test
    fun `the runtime's other fatal failures pass on`() {

        val exhausted = OutOfMemoryError("Java heap space")

        assertFailure { reaching { throw exhausted } }.isSameInstanceAs(exhausted)
    }

    @Suppress("unused")
    private fun failingToLink(): Nothing = throw NoSuchMethodError("ScalableStreamConsumer.ackUpToVector")
}
