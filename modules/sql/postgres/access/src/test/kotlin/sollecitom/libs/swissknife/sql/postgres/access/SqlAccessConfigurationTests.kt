package sollecitom.libs.swissknife.sql.postgres.access

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.extracting
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isSuccess
import assertk.assertions.prop
import assertk.assertions.single
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.NotAccepted
import sollecitom.libs.swissknife.configuration.domain.ConfigurationProblem.OutOfRange
import sollecitom.libs.swissknife.configuration.domain.ConfigurationRefused
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.configuration.domain.Key
import sollecitom.libs.swissknife.configuration.domain.UnknownKeys
import sollecitom.libs.swissknife.kotlin.extensions.throwables.catchingFailures
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolInitialSize
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolMaximumLifetime
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.PoolMaximumSize
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.SocketTimeout
import sollecitom.libs.swissknife.sql.postgres.access.SqlClientSettings.TransactionIdleTimeout
import sollecitom.libs.swissknife.test.utils.assertions.failedThrowing
import java.net.URLEncoder
import kotlin.text.Charsets.UTF_8
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

// Reading settings never connects, so these need no database.
class SqlAccessConfigurationTests {

    private val configuration = SqlAccessConfiguration(root = "postgres", unknownKeys = UnknownKeys.Refuse)

    @Test
    fun `reading the client's settings from an environment that sets only where and as whom it connects`() {

        val settings = configuration.clientSettings(environment())

        assertThat(settings.effectivePoolMaximumSize).isEqualTo(10)
        assertThat(settings.effectivePoolInitialSize).isEqualTo(10)
        assertThat(settings.poolMinimumIdle).isEqualTo(0)
        assertThat(settings.poolAcquireTimeout).isEqualTo(10.seconds)
        assertThat(settings.poolIdleTimeout).isEqualTo(30.minutes)
        assertThat(settings.poolMaximumLifetime).isEqualTo(PoolMaximumLifetime.Unlimited)
        assertThat(settings.statementTimeout).isEqualTo(30.seconds)
        assertThat(settings.transactionIdleTimeout).isEqualTo(TransactionIdleTimeout.ServerDefault)
        assertThat(settings.effectiveSocketTimeout).isEqualTo(40.seconds)
        assertThat(settings.fetchSize).isEqualTo(1000)
    }

    @Test
    fun `reading the client's settings from an environment that sets every one`() {

        val settings = configuration.clientSettings(environment(
            configuration.poolMaximumSize to "4", configuration.poolInitialSize to "2", configuration.poolMinimumIdle to "1", configuration.poolAcquireTimeout to "100ms",
            configuration.poolIdleTimeout to "10s", configuration.poolMaximumLifetime to "30s", configuration.statementTimeout to "5s", configuration.transactionIdleTimeout to "1m",
            configuration.socketTimeout to "6s", configuration.fetchSize to "50",
        ))

        assertThat(settings).isEqualTo(SqlClientSettings(
            settings.connection, PoolMaximumSize.Configured(4), PoolInitialSize.Configured(2), 1, 100.toDuration(), 10.seconds, PoolMaximumLifetime.Limited(30.seconds), 5.seconds, TransactionIdleTimeout.Limited(1.minutes), SocketTimeout.Configured(6.seconds), 50,
        ))
    }

    @Test
    fun `reading a transaction idle timeout that's off`() {

        val settings = configuration.clientSettings(environment(configuration.transactionIdleTimeout to "off"))

        assertThat(settings.transactionIdleTimeout).isEqualTo(TransactionIdleTimeout.Off)
    }

    @Test
    fun `deriving the pool's initial size from a maximum size below the default initial size`() {

        val settings = configuration.clientSettings(environment(configuration.poolMaximumSize to "4"))

        assertThat(settings.effectivePoolMaximumSize).isEqualTo(4)
        assertThat(settings.effectivePoolInitialSize).isEqualTo(4)
    }

    @Test
    fun `deriving the pool's maximum size from an initial size above the default maximum`() {

        val settings = configuration.clientSettings(environment(configuration.poolInitialSize to "20"))

        assertThat(settings.effectivePoolMaximumSize).isEqualTo(20)
    }

    @Test
    fun `attempting to read settings below the pool's floors, contradicting each other, and not whole milliseconds, all at once`() {

        val attempt = catchingFailures {
            configuration.clientSettings(environment(
                configuration.poolIdleTimeout to "9s", configuration.poolMaximumLifetime to "29s", configuration.statementTimeout to "1500us", configuration.fetchSize to "0",
            ))
        }

        val problems = assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems)
        problems.extracting { (it as OutOfRange).setting }.containsExactlyInAnyOrder(configuration.poolIdleTimeout.name, configuration.poolMaximumLifetime.name, configuration.statementTimeout.name, configuration.fetchSize.name)
    }

    @Test
    fun `attempting to read pool sizes that contradict each other`() {

        val attempt = catchingFailures { configuration.clientSettings(environment(configuration.poolMaximumSize to "4", configuration.poolInitialSize to "5", configuration.poolMinimumIdle to "6")) }

        val problems = assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems)
        problems.extracting { (it as OutOfRange).setting }.containsExactlyInAnyOrder(configuration.poolInitialSize.name, configuration.poolMinimumIdle.name)
    }

    @Test
    fun `attempting to read a socket timeout no longer than the statement timeout`() {

        val attempt = catchingFailures { configuration.clientSettings(environment(configuration.statementTimeout to "5s", configuration.socketTimeout to "5s")) }

        val refusal = assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<OutOfRange>()
        refusal.prop(OutOfRange::setting).isEqualTo(configuration.socketTimeout.name)
        refusal.prop(OutOfRange::accepts).contains(configuration.statementTimeout.name)
    }

    @ParameterizedTest
    @ValueSource(strings = ["logServerErrorDetail=true", "readOnly=true", "autosave=always", "preferQueryMode=simple", "reWriteBatchedInserts=true", "options=-c%20statement_timeout%3D0", "options=--idle-in-transaction-session-timeout%3D0", "maxSize=4", "maxAcquireTime=PT1S", "defaultRowFetchSize=100", "cancelSignalTimeout=0"])
    fun `attempting to read a URL option the client refuses, as what it overrides or a promise it would break`(option: String) {

        val attempt = catchingFailures { configuration.clientSettings(environment(url = "$URL?$option")) }

        val refusal = assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<NotAccepted>()
        refusal.prop(NotAccepted::setting).isEqualTo("${configuration.connection.connection.url.name}?${option.substringBefore('=')}")
    }

    @Test
    fun `reading URL options that only tune the driver`() {

        val query = listOf("logServerErrorDetail=false", "readOnly=false", "autosave=never", "preferQueryMode=extendedCacheEverything", "cancelSignalTimeout=5", "prepareThreshold=0", "options=${URLEncoder.encode("-c lock_timeout=5s", UTF_8)}").joinToString("&")

        val attempt = catchingFailures { configuration.clientSettings(environment(url = "$URL?$query")) }

        assertThat(attempt).isSuccess()
    }

    @ParameterizedTest
    @ValueSource(strings = ["maxSize=4", "maxAcquireTime=PT1S"])
    fun `naming the setting that replaces each R2DBC pool option in the refusal`(option: String) {

        val replacement = if (option.startsWith("maxSize")) configuration.poolMaximumSize else configuration.poolAcquireTimeout

        val attempt = catchingFailures { configuration.clientSettings(environment(url = "$URL?$option")) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<NotAccepted>().prop(NotAccepted::reason).contains(replacement.name)
    }

    @Test
    fun `naming each server setting the client sets on each connection in the refusal`() {

        val attempt = catchingFailures { configuration.clientSettings(environment(url = "$URL?options=${URLEncoder.encode("-c statement_timeout=0", UTF_8)}")) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<NotAccepted>().prop(NotAccepted::reason).contains(configuration.statementTimeout.name)
    }

    @Test
    fun `reading the settings beside every key the client and its connection declare, and a misspelt one`() {

        val every = configuration.keys.filterNot { it in setOf(configuration.connection.connection.url, configuration.connection.connection.username, configuration.connection.connection.password, configuration.poolMaximumSize, configuration.poolInitialSize, configuration.socketTimeout) }
        val environment = environmentOf(baseSettings() + every.associate { it.name to defaultTextOf(it) } + mapOf("postgres.pool.maximum.sise" to "4"))

        val attempt = catchingFailures { configuration.clientSettings(environment) }

        assertThat(attempt).failedThrowing<ConfigurationRefused>().prop(ConfigurationRefused::problems).single().isInstanceOf<ConfigurationProblem.UnknownSetting>()
    }

    @Test
    fun `declaring every key once across the client and its connection`() {

        val names = configuration.keys.map { it.name }

        assertThat(names.groupingBy { it }.eachCount().filterValues { it > 1 }.keys).isEmpty()
    }

    private fun defaultTextOf(key: Key<*>): String = when (key) {
        configuration.poolMaximumLifetime -> "unlimited"
        configuration.transactionIdleTimeout -> "off"
        else -> key(environmentOf(baseSettings())).toString()
    }

    private fun environment(vararg settings: Pair<Key<*>, String>, url: String = URL) = environmentOf(baseSettings(url) + settings.associate { (key, value) -> key.name to value })

    private fun environmentOf(settings: Map<String, String>) = Environment.from(*settings.toList().toTypedArray())

    private fun baseSettings(url: String = URL) = mapOf(configuration.connection.connection.url.name to url, configuration.connection.connection.username.name to "user", configuration.connection.connection.password.name to "not-a-real-password")

    private fun Int.toDuration() = kotlin.time.Duration.parse("${this}ms")

    private companion object {
        // Any database: reading settings never connects.
        const val URL = "postgresql://localhost:5432/database"
    }
}
