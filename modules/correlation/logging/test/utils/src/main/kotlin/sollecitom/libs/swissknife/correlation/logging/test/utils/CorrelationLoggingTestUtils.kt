package sollecitom.libs.swissknife.correlation.logging.test.utils

import kotlinx.coroutines.CoroutineScope
import sollecitom.libs.swissknife.core.utils.TimeGenerator
import sollecitom.libs.swissknife.core.utils.UniqueIdGenerator
import sollecitom.libs.swissknife.correlation.core.domain.context.InvocationContext
import sollecitom.libs.swissknife.correlation.core.test.utils.context.create
import sollecitom.libs.swissknife.correlation.core.test.utils.testWithInvocationContext
import sollecitom.libs.swissknife.correlation.logging.utils.withLoggingContext

context(time: TimeGenerator, ids: UniqueIdGenerator)
suspend fun testWithInvocationLoggingContext(
    invocationContext: InvocationContext<*> = InvocationContext.create(),
    convert: (InvocationContext<*>) -> String = InvocationContext<*>::toString,
    testBody: suspend context(InvocationContext<*>) CoroutineScope.(InvocationContext<*>) -> Unit
): Unit = testWithInvocationContext(invocationContext = invocationContext) {
    val scope = this
    withLoggingContext(invocationContext, convert) { testBody(invocationContext, scope, invocationContext) }
}
