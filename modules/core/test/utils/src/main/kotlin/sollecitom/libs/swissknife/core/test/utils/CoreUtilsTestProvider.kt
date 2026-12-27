package sollecitom.libs.swissknife.core.test.utils

import sollecitom.libs.swissknife.core.domain.identity.InstanceInfo
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.core.utils.from

val Generators.Companion.testProvider: Generators by lazy { Generators.from() }

private val testInstanceInfo = InstanceInfo(nodeName = "test-instance-node-name".let(::Name), groupName = "test-instance-group-name".let(::Name))