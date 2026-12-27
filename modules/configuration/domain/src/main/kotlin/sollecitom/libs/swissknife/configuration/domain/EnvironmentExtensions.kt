package sollecitom.libs.swissknife.configuration.domain

import sollecitom.libs.swissknife.core.domain.identity.InstanceInfo

fun Environment.instanceInfo(): InstanceInfo = InstanceInfo(EnvironmentKey.instanceNodeName(this), EnvironmentKey.instanceGroupName(this))
