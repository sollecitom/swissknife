package sollecitom.libs.swissknife.pulsar.domain

import java.net.URI
import kotlin.time.Duration

/**
 * What a Pulsar client is created from: the [brokerUrl], its timeouts, and [otherSettings], the rest of Pulsar's own client settings, by the names Pulsar's `ClientBuilder.loadConf` accepts.
 * [PulsarClientConfiguration.settings] reads them from an environment.
 */
data class PulsarClientSettings(val brokerUrl: URI, val connectionTimeout: Duration, val operationTimeout: Duration, val lookupTimeout: Duration, val otherSettings: Map<String, String>) {

    companion object {

        /** The names of the settings Pulsar's `ClientBuilder.loadConf` accepts. A test checks them against the Pulsar version in use. */
        val names: Set<String> = setOf(
            "serviceUrl", "serviceUrlQuarantineInitDurationMs", "serviceUrlQuarantineMaxDurationMs", "authPluginClassName", "authParams", "authParamMap", "originalPrincipal",
            "operationTimeoutMs", "lookupTimeoutMs", "statsIntervalSeconds", "numIoThreads", "numListenerThreads", "connectionsPerBroker", "connectionMaxIdleSeconds", "useTcpNoDelay",
            "useTls", "tlsKeyFilePath", "tlsCertificateFilePath", "tlsTrustCertsFilePath", "tlsAllowInsecureConnection", "tlsHostnameVerificationEnable", "tlsFactoryClassName", "tlsFactoryConfig",
            "concurrentLookupRequest", "maxLookupRequest", "maxLookupRedirects", "maxNumberOfRejectedRequestPerConnection", "keepAliveIntervalSeconds", "connectionTimeoutMs", "requestTimeoutMs",
            "readTimeoutMs", "autoCertRefreshSeconds", "initialBackoffIntervalNanos", "maxBackoffIntervalNanos", "enableBusyWait", "listenerName", "useKeyStoreTls", "sslProvider", "jsseProvider",
            "jcaProvider", "tlsKeyStoreType", "tlsKeyStorePath", "tlsKeyStorePassword", "tlsTrustStoreType", "tlsTrustStorePath", "tlsTrustStorePassword", "tlsCiphers", "tlsProtocols",
            "memoryLimitBytes", "proxyServiceUrl", "proxyProtocol", "enableTransaction", "dnsLookupBindAddress", "dnsLookupBindPort", "dnsServerAddresses", "socks5ProxyAddress",
            "socks5ProxyUsername", "socks5ProxyPassword", "socks5ProxyScope", "description", "lookupProperties", "tracingEnabled",
        )
    }
}
