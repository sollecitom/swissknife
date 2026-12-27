package sollecitom.libs.swissknife.sql.reactive.utils

import sollecitom.libs.swissknife.core.domain.lifecycle.ShutdownScope
import sollecitom.libs.swissknife.readiness.domain.ClientAndCheck
import sollecitom.libs.swissknife.sql.domain.SqlConnectionOptions
import io.r2dbc.spi.ConnectionFactories
import io.r2dbc.spi.ConnectionFactoryOptions
import io.r2dbc.spi.ConnectionFactoryOptions.DRIVER
import io.r2dbc.spi.ConnectionFactoryOptions.PROTOCOL
import org.springframework.r2dbc.core.DatabaseClient
import reactor.core.Disposable
import kotlin.time.Duration
import kotlin.time.toJavaDuration

fun SqlConnectionOptions.createR2dbcClient(connectTimeout: Duration? = null): DatabaseClient = asConnectionFactoryOptions(connectTimeout).build().let(ConnectionFactories::get).let(DatabaseClient::create)

/** A client drawing connections from a pool. [customize] sets connection factory options last, so they win over these options, and can set the pool's own options. */
fun SqlConnectionOptions.createPooledR2dbcClient(connectTimeout: Duration? = null, customize: ConnectionFactoryOptions.Builder.() -> Unit = {}): DatabaseClient = asConnectionFactoryOptions(connectTimeout).apply(customize).build().pooled().let(ConnectionFactories::get).let(DatabaseClient::create)

/** Releases this client's connections as a step of the shutdown in progress, logging under the name of [DatabaseClient], whose implementations are a framework's own. For a client held on its own, such as one a database migrator uses. */
context(shutdown: ShutdownScope)
suspend fun DatabaseClient.shutdown() = shutdown.stopping(this, namedAfter = DatabaseClient::class) { (connectionFactory as? Disposable)?.dispose() }

/** Releases the paired client's connections, as [DatabaseClient.shutdown] does, so a client held with its readiness check shuts down as other clients held that way do. */
context(shutdown: ShutdownScope)
suspend fun ClientAndCheck<DatabaseClient>.shutdown() = value.shutdown()

fun SqlConnectionOptions.asConnectionFactoryOptions(connectTimeout: Duration? = null): ConnectionFactoryOptions.Builder = r2dbcURI.toString().let(ConnectionFactoryOptions::parse).let(ConnectionFactoryOptions.builder()::from).option(ConnectionFactoryOptions.USER, user.value).option(ConnectionFactoryOptions.PASSWORD, password.value).apply { connectTimeout?.toJavaDuration()?.let { option(ConnectionFactoryOptions.CONNECT_TIMEOUT, it) } }

internal fun ConnectionFactoryOptions.pooled(): ConnectionFactoryOptions = ConnectionFactoryOptions.builder().from(this).option(PROTOCOL, getRequiredValue(DRIVER).toString()).option(DRIVER, POOLING_DRIVER).build()

private const val POOLING_DRIVER = "pool"
