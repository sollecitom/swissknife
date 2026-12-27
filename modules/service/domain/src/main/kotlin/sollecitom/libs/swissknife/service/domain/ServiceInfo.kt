package sollecitom.libs.swissknife.service.domain

import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.EnvironmentKey
import sollecitom.libs.swissknife.core.domain.identity.Id
import sollecitom.libs.swissknife.core.domain.identity.InstanceInfo
import sollecitom.libs.swissknife.core.domain.identity.fromString
import sollecitom.libs.swissknife.core.domain.identity.factory.invoke
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.utils.UniqueIdGenerator

/**
 * Identifies a service instance by a unique ID and a service name.
 * It's the caller's identity for everything the service does, so a service puts it in scope once, by delegation (`ServiceInfo by ServiceInfo.fromEnvironment(environment, serviceName)`), and code that needs it takes it as a context parameter.
 * Two values made by its factories are equal when their ID and name are.
 */
interface ServiceInfo {

    val instanceId: Id
    val name: Name

    companion object
}

/** The identity of the instance [instanceId] of the service [name]. */
fun ServiceInfo.Companion.create(instanceId: Id, name: Name): ServiceInfo = ServiceInfoData(instanceId = instanceId, name = name)

/** The identity of a new instance of the service [name], with an ID drawn from [ids]. */
context(ids: UniqueIdGenerator)
fun ServiceInfo.Companion.withName(name: Name): ServiceInfo = create(instanceId = ids.newId(), name = name)

/** The identity of this instance of the service [name], with the instance ID the environment gives as the node name. */
fun ServiceInfo.Companion.fromEnvironment(environment: Environment, name: Name): ServiceInfo = create(instanceId = Id.fromString(EnvironmentKey.instanceNodeName(environment).value), name = name)

/** How logs and diagnostics name this instance: its service name and instance ID. The same however the value is provided, by delegation included, where `toString` would name the delegating class. */
val ServiceInfo.description: String get() = "${name.value} instance ${instanceId.stringValue}"

/** Creates an [InstanceInfo] for a specific module within this service. */
fun ServiceInfo.withModuleName(module: Name): InstanceInfo = InstanceInfo(nodeName = Name(instanceId.stringValue), groupName = Name("${name.value}$MODULE_NAME_SEPARATOR${module.value}"))

private data class ServiceInfoData(override val instanceId: Id, override val name: Name) : ServiceInfo {

    override fun toString() = description
}

private const val MODULE_NAME_SEPARATOR = "."
