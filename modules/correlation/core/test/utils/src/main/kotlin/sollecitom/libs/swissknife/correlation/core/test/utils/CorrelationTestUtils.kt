package sollecitom.libs.swissknife.correlation.core.test.utils

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import sollecitom.libs.swissknife.core.utils.TimeGenerator
import sollecitom.libs.swissknife.core.utils.UniqueIdGenerator
import sollecitom.libs.swissknife.correlation.core.domain.context.InvocationContext
import sollecitom.libs.swissknife.correlation.core.test.utils.context.create

context(time: TimeGenerator, ids: UniqueIdGenerator)
suspend fun testWithInvocationContext(
    invocationContext: InvocationContext<*> = InvocationContext.create(),
    testBody: suspend context(InvocationContext<*>) CoroutineScope.(InvocationContext<*>) -> Unit
): Unit = coroutineScope { testBody(invocationContext, this, invocationContext) }
