package sollecitom.libs.swissknife.sql.postgres.connection

import org.postgresql.PGProperty
import org.postgresql.PGProperty.ADAPTIVE_FETCH
import org.postgresql.PGProperty.ADAPTIVE_FETCH_MAXIMUM
import org.postgresql.PGProperty.ADAPTIVE_FETCH_MINIMUM
import org.postgresql.PGProperty.ALLOW_ENCODING_CHANGES
import org.postgresql.PGProperty.APPLICATION_NAME
import org.postgresql.PGProperty.ASSUME_MIN_SERVER_VERSION
import org.postgresql.PGProperty.AUTHENTICATION_PLUGIN_CLASS_NAME
import org.postgresql.PGProperty.AUTOSAVE
import org.postgresql.PGProperty.BINARY_TRANSFER
import org.postgresql.PGProperty.BINARY_TRANSFER_DISABLE
import org.postgresql.PGProperty.BINARY_TRANSFER_ENABLE
import org.postgresql.PGProperty.CANCEL_SIGNAL_TIMEOUT
import org.postgresql.PGProperty.CHANNEL_BINDING
import org.postgresql.PGProperty.CLASS_LOADER_STRATEGY
import org.postgresql.PGProperty.CLEANUP_SAVEPOINTS
import org.postgresql.PGProperty.CONNECT_EXECUTOR
import org.postgresql.PGProperty.CONNECT_EXECUTOR_ARG
import org.postgresql.PGProperty.CONNECT_TIMEOUT
import org.postgresql.PGProperty.CONVERT_BOOLEAN_TO_NUMERIC
import org.postgresql.PGProperty.CURRENT_SCHEMA
import org.postgresql.PGProperty.DATABASE_METADATA_CACHE_FIELDS
import org.postgresql.PGProperty.DATABASE_METADATA_CACHE_FIELDS_MIB
import org.postgresql.PGProperty.DEFAULT_ROW_FETCH_SIZE
import org.postgresql.PGProperty.DISABLE_COLUMN_SANITISER
import org.postgresql.PGProperty.ESCAPE_SYNTAX_CALL_MODE
import org.postgresql.PGProperty.FLUSH_CACHE_ON_DDL
import org.postgresql.PGProperty.GROUP_STARTUP_PARAMETERS
import org.postgresql.PGProperty.GSS_ENC_MODE
import org.postgresql.PGProperty.GSS_LIB
import org.postgresql.PGProperty.GSS_RESPONSE_TIMEOUT
import org.postgresql.PGProperty.GSS_USE_DEFAULT_CREDS
import org.postgresql.PGProperty.HIDE_UNPRIVILEGED_OBJECTS
import org.postgresql.PGProperty.HOST_RECHECK_SECONDS
import org.postgresql.PGProperty.JAAS_APPLICATION_NAME
import org.postgresql.PGProperty.JAAS_LOGIN
import org.postgresql.PGProperty.KERBEROS_SERVER_NAME
import org.postgresql.PGProperty.LOAD_BALANCE_HOSTS
import org.postgresql.PGProperty.LOCAL_SOCKET_ADDRESS
import org.postgresql.PGProperty.LOGGER_FILE
import org.postgresql.PGProperty.LOGGER_LEVEL
import org.postgresql.PGProperty.LOGIN_TIMEOUT
import org.postgresql.PGProperty.LOG_SERVER_ERROR_DETAIL
import org.postgresql.PGProperty.LOG_UNCLOSED_CONNECTIONS
import org.postgresql.PGProperty.MAX_RESULT_BUFFER
import org.postgresql.PGProperty.MAX_SEND_BUFFER_SIZE
import org.postgresql.PGProperty.OPTIONS
import org.postgresql.PGProperty.PASSWORD
import org.postgresql.PGProperty.PEM_KEY_ALGORITHM
import org.postgresql.PGProperty.PG_DBNAME
import org.postgresql.PGProperty.PG_HOST
import org.postgresql.PGProperty.PG_PORT
import org.postgresql.PGProperty.PREFER_QUERY_MODE
import org.postgresql.PGProperty.PREPARED_STATEMENT_CACHE_QUERIES
import org.postgresql.PGProperty.PREPARED_STATEMENT_CACHE_SIZE_MIB
import org.postgresql.PGProperty.PREPARE_THRESHOLD
import org.postgresql.PGProperty.PROTOCOL_VERSION
import org.postgresql.PGProperty.QUERY_TIMEOUT
import org.postgresql.PGProperty.QUOTE_RETURNING_IDENTIFIERS
import org.postgresql.PGProperty.READ_ONLY
import org.postgresql.PGProperty.READ_ONLY_MODE
import org.postgresql.PGProperty.RECEIVE_BUFFER_SIZE
import org.postgresql.PGProperty.REPLICATION
import org.postgresql.PGProperty.REQUIRE_AUTH
import org.postgresql.PGProperty.REWRITE_BATCHED_INSERTS
import org.postgresql.PGProperty.REWRITE_BATCHED_INSERTS_SIZE
import org.postgresql.PGProperty.SCRAM_MAX_ITERATIONS
import org.postgresql.PGProperty.SEND_BUFFER_SIZE
import org.postgresql.PGProperty.SERVICE
import org.postgresql.PGProperty.SOCKET_FACTORY
import org.postgresql.PGProperty.SOCKET_FACTORY_ARG
import org.postgresql.PGProperty.SOCKET_TIMEOUT
import org.postgresql.PGProperty.SSL
import org.postgresql.PGProperty.SSL_CERT
import org.postgresql.PGProperty.SSL_FACTORY
import org.postgresql.PGProperty.SSL_FACTORY_ARG
import org.postgresql.PGProperty.SSL_HOSTNAME_VERIFIER
import org.postgresql.PGProperty.SSL_KEY
import org.postgresql.PGProperty.SSL_MODE
import org.postgresql.PGProperty.SSL_NEGOTIATION
import org.postgresql.PGProperty.SSL_PASSWORD
import org.postgresql.PGProperty.SSL_PASSWORD_CALLBACK
import org.postgresql.PGProperty.SSL_RESPONSE_TIMEOUT
import org.postgresql.PGProperty.SSL_ROOT_CERT
import org.postgresql.PGProperty.SSPI_SERVICE_CLASS
import org.postgresql.PGProperty.STRING_TYPE
import org.postgresql.PGProperty.TARGET_SERVER_TYPE
import org.postgresql.PGProperty.TCP_KEEP_ALIVE
import org.postgresql.PGProperty.TCP_NO_DELAY
import org.postgresql.PGProperty.UNKNOWN_LENGTH
import org.postgresql.PGProperty.USER
import org.postgresql.PGProperty.USE_SPNEGO
import org.postgresql.PGProperty.XML_FACTORY_FACTORY
import org.postgresql.util.PGPropertyUtil

/*
 * Every option the driver reads from a connection URL, each accepted with a check of its value or refused with the reason its refusal gives, and R2DBC's names, each refused naming what replaces it.
 * An option is accepted only when nothing downstream overrides it: the pool's set-up of each connection, the statements it runs on a new one, the client's own properties, or the driver's start-up parameters.
 * Names match exactly, as the driver reads them; a test fails when the driver gains an option this doesn't classify.
 */
internal class UrlOptionClassification(private val names: ConnectionSettingNames) {

    /** What happens to the URL query option called [name]. */
    fun verdictOn(name: String): UrlOptionVerdict = acceptedOptions[name] ?: refusedOptions[name] ?: r2dbcNames[name] ?: redirectingServiceName(name) ?: unknown(name)

    /** The driver's options accepted, each with the check of its value. */
    val acceptedOptions: Map<String, UrlOptionVerdict.Accepted> = mapOf(
        SSL_MODE to OptionValue.OneOf(SSL_MODE.choices()),
        SSL to OptionValue.TrueOrFalse,
        SSL_NEGOTIATION to OptionValue.OneOf(SSL_NEGOTIATION.choices()),
        APPLICATION_NAME to OptionValue.ApplicationName,
        SSL_ROOT_CERT to OptionValue.ReadableFile,
        SSL_CERT to OptionValue.ReadableFile,
        SSL_KEY to OptionValue.ReadableFile,
        SSL_PASSWORD to OptionValue.NotEmpty,
        CHANNEL_BINDING to OptionValue.OneOf(CHANNEL_BINDING.choices()),
        CURRENT_SCHEMA to OptionValue.NotEmpty,
        OPTIONS to OptionValue.ServerSettings(names),
        TARGET_SERVER_TYPE to OptionValue.OneOf(TARGET_SERVER_TYPE.choices()),
        LOAD_BALANCE_HOSTS to OptionValue.TrueOrFalse,
        HOST_RECHECK_SECONDS to OptionValue.WholeNumber(atLeast = 0),
        TCP_KEEP_ALIVE to OptionValue.TrueOrFalse,
        TCP_NO_DELAY to OptionValue.TrueOrFalse,
        PREPARED_STATEMENT_CACHE_QUERIES to OptionValue.WholeNumber(atLeast = 0),
        PREPARED_STATEMENT_CACHE_SIZE_MIB to OptionValue.WholeNumber(atLeast = 0),
    ).entries.associate { (option, value) -> option.getName() to UrlOptionVerdict.Accepted(value) }

    /** The driver's options refused, each with the reason. */
    val refusedOptions: Map<String, UrlOptionVerdict.Refused> = listOf(
        setByTheClient(),
        redirectingOrCarryingCredentials(),
        loadingAClassNamedInConfiguration(),
        changingHowValuesAreEncodedOrNamed(),
        withNoNeedFoundYet(),
    ).flatMap { it.entries }.associate { (option, reason) -> option.getName() to UrlOptionVerdict.Refused(reason) }

    /** R2DBC's names for options, refused naming what replaces each one: the driver's name for it, a setting, or why it has no counterpart. */
    val r2dbcNames: Map<String, UrlOptionVerdict.Refused> = r2dbcNamesWithACounterpart().mapValues { (_, replacement) -> UrlOptionVerdict.Refused("R2DBC's name for it: $replacement") } + r2dbcNamesWithNoCounterpart()

    private fun setByTheClient(): Map<PGProperty, String> = mapOf(
        CONNECT_TIMEOUT to "set by the client: use '${names.connectionTimeout}', a duration in whole seconds, such as 5s",
        SOCKET_TIMEOUT to "set by the client: use '${names.responseTimeout}' for reads while a connection opens; reads on an open connection are bounded by whoever uses it",
        LOGIN_TIMEOUT to "set by the client: use '${names.loginTimeout}', a duration, such as 15s",
        CONNECT_EXECUTOR to "set by the client, which opens connections on virtual threads",
        CONNECT_EXECUTOR_ARG to "set by the client, which opens connections on virtual threads",
        LOG_SERVER_ERROR_DETAIL to "set by the client to false, so the server's detail line, which can carry row values, stays out of exception messages",
        READ_ONLY to "overridden by the pool, which marks each connection it lends read-write: use a transaction definition with read-only access instead",
        READ_ONLY_MODE to "overridden by the pool, which marks each connection it lends read-write: use a transaction definition with read-only access instead",
        DEFAULT_ROW_FETCH_SIZE to "set by the client: use '${names.fetchSize}'",
        ADAPTIVE_FETCH to "would change how many rows each fetch of a streamed read holds, which '${names.fetchSize}' sets",
        ADAPTIVE_FETCH_MINIMUM to "would change how many rows each fetch of a streamed read holds, which '${names.fetchSize}' sets",
        ADAPTIVE_FETCH_MAXIMUM to "would change how many rows each fetch of a streamed read holds, which '${names.fetchSize}' sets",
        QUERY_TIMEOUT to "set by the client: use '${names.statementTimeout}', which the server enforces",
        CANCEL_SIGNAL_TIMEOUT to "would change how long cancelling a statement may take, which the client's cancellation relies on",
        AUTOSAVE to "would roll a failed statement back to a savepoint, so it no longer fails its transaction, which the client relies on",
        CLEANUP_SAVEPOINTS to "would roll a failed statement back to a savepoint, so it no longer fails its transaction, which the client relies on",
        PREFER_QUERY_MODE to "would stop the driver using server-side cursors and bound parameters, which the client's streamed reads rely on",
        REWRITE_BATCHED_INSERTS to "would change the update counts a batch returns, which the client hands back",
        REWRITE_BATCHED_INSERTS_SIZE to "would change the update counts a batch returns, which the client hands back",
        MAX_RESULT_BUFFER to "would fail reads the client already bounds, by a cap on bounded reads and by fetching streamed reads a batch at a time",
    )

    private fun redirectingOrCarryingCredentials(): Map<PGProperty, String> = mapOf(
        PG_HOST to REDIRECTS,
        PG_PORT to REDIRECTS,
        PG_DBNAME to REDIRECTS,
        SERVICE to REDIRECTS,
        USER to "carries credentials: set '${names.username}' instead",
        PASSWORD to "carries credentials: set '${names.password}' instead",
        REPLICATION to "opens a replication connection, which runs no ordinary statements",
    )

    private fun loadingAClassNamedInConfiguration(): Map<PGProperty, String> = listOf(
        SSL_FACTORY,
        SSL_FACTORY_ARG,
        SSL_HOSTNAME_VERIFIER,
        SSL_PASSWORD_CALLBACK,
        SOCKET_FACTORY,
        SOCKET_FACTORY_ARG,
        AUTHENTICATION_PLUGIN_CLASS_NAME,
        XML_FACTORY_FACTORY,
        CLASS_LOADER_STRATEGY,
    ).associateWith { LOADS_A_CLASS }

    private fun changingHowValuesAreEncodedOrNamed(): Map<PGProperty, String> = listOf(
        ALLOW_ENCODING_CHANGES,
        BINARY_TRANSFER,
        BINARY_TRANSFER_ENABLE,
        BINARY_TRANSFER_DISABLE,
        STRING_TYPE,
        CONVERT_BOOLEAN_TO_NUMERIC,
        UNKNOWN_LENGTH,
        DISABLE_COLUMN_SANITISER,
        QUOTE_RETURNING_IDENTIFIERS,
        ESCAPE_SYNTAX_CALL_MODE,
    ).associateWith { "changes how values are encoded or named, which the client's row reading relies on" }

    // No R2DBC option maps to any of these, so refusing them refuses nothing a configuration could set before; each is accepted by moving it to the accepted options, with a check of its value.
    // The driver still reads the options it deprecates, so they're classified too.
    @Suppress("DEPRECATION")
    private fun withNoNeedFoundYet(): Map<PGProperty, String> = listOf(
        ASSUME_MIN_SERVER_VERSION,
        GROUP_STARTUP_PARAMETERS,
        PROTOCOL_VERSION,
        PREPARE_THRESHOLD,
        FLUSH_CACHE_ON_DDL,
        DATABASE_METADATA_CACHE_FIELDS,
        DATABASE_METADATA_CACHE_FIELDS_MIB,
        HIDE_UNPRIVILEGED_OBJECTS,
        LOG_UNCLOSED_CONNECTIONS,
        LOGGER_FILE,
        LOGGER_LEVEL,
        LOCAL_SOCKET_ADDRESS,
        RECEIVE_BUFFER_SIZE,
        SEND_BUFFER_SIZE,
        MAX_SEND_BUFFER_SIZE,
        SSL_RESPONSE_TIMEOUT,
        PEM_KEY_ALGORITHM,
        REQUIRE_AUTH,
        SCRAM_MAX_ITERATIONS,
        GSS_ENC_MODE,
        GSS_LIB,
        GSS_RESPONSE_TIMEOUT,
        GSS_USE_DEFAULT_CREDS,
        JAAS_APPLICATION_NAME,
        JAAS_LOGIN,
        KERBEROS_SERVER_NAME,
        SSPI_SERVICE_CLASS,
        USE_SPNEGO,
    ).associateWith { "isn't supported yet, since nothing has needed it" }

    private fun r2dbcNamesWithACounterpart(): Map<String, String> = mapOf(
        "maxSize" to "set '${names.poolMaximumSize}' instead",
        "maxAcquireTime" to "set '${names.poolAcquireTimeout}' instead",
        "sslMode" to "use '${SSL_MODE.getName()}'",
        "sslnegotiation" to "use '${SSL_NEGOTIATION.getName()}'",
        "channel_binding" to "use '${CHANNEL_BINDING.getName()}'",
        "sslRootCert" to "use '${SSL_ROOT_CERT.getName()}'",
        "sslCert" to "use '${SSL_CERT.getName()}'",
        "sslKey" to "use '${SSL_KEY.getName()}'",
        "sslPassword" to "use '${SSL_PASSWORD.getName()}'",
        "schema" to "use '${CURRENT_SCHEMA.getName()}'",
        "applicationName" to "use '${APPLICATION_NAME.getName()}'",
        "hostRecheckTime" to "use '${HOST_RECHECK_SECONDS.getName()}', a whole number of seconds",
        "initialSize" to "set '${names.poolInitialSize}' instead",
        "minIdle" to "set '${names.poolMinimumIdle}' instead",
        "maxIdleTime" to "set '${names.poolIdleTimeout}' instead",
        "maxLifeTime" to "set '${names.poolMaximumLifetime}' instead",
        "statementTimeout" to "set '${names.statementTimeout}' instead",
        "fetchSize" to "set '${names.fetchSize}' instead",
        "lockWaitTimeout" to "use '${OPTIONS.getName()}=-c lock_timeout=…'",
        "database" to "name the database in the URL's path",
    )

    private fun r2dbcNamesWithNoCounterpart(): Map<String, UrlOptionVerdict.Refused> = mapOf(
        "timeZone" to "R2DBC's option, with no counterpart: the driver always sends the JVM's time zone at start-up",
        "sslHostnameVerifier" to "R2DBC's option, whose counterpart, '${SSL_HOSTNAME_VERIFIER.getName()}', $LOADS_A_CLASS",
    ).mapValues { (_, reason) -> UrlOptionVerdict.Refused(reason) } + r2dbcPoolOptions.associateWith { UrlOptionVerdict.Refused("an option of R2DBC's pool, with no counterpart in the client's") } + r2dbcInternals.associateWith { UrlOptionVerdict.Refused("an option of R2DBC's driver or its network library, with no counterpart in the JDBC driver") }

    // The driver reads `host`, `port` and `dbname`, however they're spelt, as the host, port and database.
    private fun redirectingServiceName(name: String): UrlOptionVerdict.Refused? = when (PGPropertyUtil.translatePGServiceToPGProperty(name)) {
        name -> null
        else -> UrlOptionVerdict.Refused(REDIRECTS)
    }

    private fun unknown(name: String): UrlOptionVerdict.Unknown {

        val nearest = acceptedOptions.keys.minBy { editDistance(it.lowercase(), name.lowercase()) }
        val suggestion = if (editDistance(nearest.lowercase(), name.lowercase()) <= MAX_DISTANCE_OF_A_SUGGESTION) "; did you mean '$nearest'?" else ""
        return UrlOptionVerdict.Unknown("names no option the client accepts$suggestion")
    }

    private companion object {
        const val REDIRECTS = "would connect somewhere other than the host and database the URL names, which is what logs show"
        const val LOADS_A_CLASS = "loads a class named in configuration, which the client doesn't allow"
        // How different an unknown name may be from an accepted one, in single-character edits, for the refusal to suggest it.
        const val MAX_DISTANCE_OF_A_SUGGESTION = 3

        val r2dbcPoolOptions = setOf("backgroundEvictionInterval", "validationDepth", "acquireRetry", "registerJmx", "postAllocate", "preRelease", "maxCreateConnectionTime", "maxValidationTime", "validationQuery", "poolName")
        val r2dbcInternals = setOf("forceBinary", "compatibilityMode", "autodetectExtensions", "extensions", "loopResources", "socket", "sslContextBuilderCustomizer", "sslSni", "preferAttachedBuffers", "maxMessageSize", "errorResponseLogLevel", "noticeLogLevel")

        fun PGProperty.choices(): List<String> = getChoices()!!.toList()

        fun editDistance(first: String, second: String): Int {

            var previous = IntArray(second.length + 1) { it }
            for (i in first.indices) {
                val current = IntArray(second.length + 1)
                current[0] = i + 1
                for (j in second.indices) {
                    val substitution = previous[j] + if (first[i] == second[j]) 0 else 1
                    current[j + 1] = minOf(substitution, previous[j + 1] + 1, current[j] + 1)
                }
                previous = current
            }
            return previous[second.length]
        }
    }
}

/** What happens to a URL query option. */
internal sealed interface UrlOptionVerdict {

    /** Accepted, if its value passes [value]'s check. */
    class Accepted(val value: OptionValue) : UrlOptionVerdict

    /** Refused whatever its value, for [reason]. */
    class Refused(val reason: String) : UrlOptionVerdict

    /** Refused as naming no option the driver or R2DBC has, for [reason], which suggests the nearest accepted name. */
    class Unknown(val reason: String) : UrlOptionVerdict
}
