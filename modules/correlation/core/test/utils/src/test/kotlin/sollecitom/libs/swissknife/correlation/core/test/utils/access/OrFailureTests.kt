package sollecitom.libs.swissknife.correlation.core.test.utils.access

import assertk.assertThat
import assertk.assertions.hasMessage
import assertk.assertions.isSuccess
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.test.utils.testProvider
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.correlation.core.domain.access.Access
import sollecitom.libs.swissknife.correlation.core.domain.access.authenticatedOrFailure
import sollecitom.libs.swissknife.correlation.core.domain.access.unauthenticatedOrFailure
import sollecitom.libs.swissknife.correlation.core.domain.context.InvocationContext
import sollecitom.libs.swissknife.correlation.core.domain.context.authenticatedOrFailure
import sollecitom.libs.swissknife.correlation.core.domain.context.unauthenticatedOrFailure
import sollecitom.libs.swissknife.correlation.core.test.utils.context.authenticated
import sollecitom.libs.swissknife.correlation.core.test.utils.context.unauthenticated
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing

@TestInstance(PER_CLASS)
private class OrFailureTests : Generators by Generators.testProvider {

    @Test
    fun `an authenticated access asked for as one`() {

        assertThat(Access.authenticated().authenticatedOrFailure()).isSuccess()
    }

    @Test
    fun `an unauthenticated access asked for as an authenticated one`() {

        assertThat(Access.unauthenticated().authenticatedOrFailure()).failedThrowing<IllegalStateException>().hasMessage("Access is unauthenticated")
    }

    @Test
    fun `an authenticated access asked for as an unauthenticated one`() {

        assertThat(Access.authenticated().unauthenticatedOrFailure()).failedThrowing<IllegalStateException>().hasMessage("Access is authenticated")
    }

    @Test
    fun `an unauthenticated invocation context asked for as an authenticated one`() {

        val context: InvocationContext<Access> = InvocationContext.unauthenticated()

        assertThat(context.authenticatedOrFailure()).failedThrowing<IllegalStateException>().hasMessage("Invocation context is unauthenticated")
    }

    @Test
    fun `an authenticated invocation context asked for as an unauthenticated one`() {

        val context: InvocationContext<Access> = InvocationContext.authenticated()

        assertThat(context.unauthenticatedOrFailure()).failedThrowing<IllegalStateException>().hasMessage("Invocation context is authenticated")
    }
}
