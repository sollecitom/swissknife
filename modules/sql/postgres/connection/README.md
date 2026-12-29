# SQL Postgres Connection

How to connect to Postgres, resolved and checked before anything connects: `PostgresConnectionConfiguration(root).resolve(environment, applicationName)` reads it from the environment, and `ResolvedPostgresConnection.of(options, settings, applicationName)` builds it from values in code. Both refuse every problem at once as a `ConfigurationRefused`. A `ResolvedPostgresConnection` makes the Postgres JDBC driver's data source with `dataSource(networkTimeoutOnceOpen)`, for a client or a migrator, and prints where it connects and its timeouts, never its credentials or the URL's query.

## Settings

Under `<root>`, beside `<root>.connection.url` and the credentials, which `SqlConnectionConfiguration` (`sql-domain`) declares:

| Setting | Default | Meaning |
|---|---|---|
| `<root>.connection.timeout` | `5s` | the TCP connects of one attempt together, in whole seconds: the driver counts one budget from the attempt's start, so time spent on a silent host counts too. Declared by `SqlConnectionConfiguration` |
| `<root>.connection.response.timeout` | `2s` | how long each read may stay silent while a host's connection opens (TLS, start-up, authentication), in whole seconds; when it passes, the attempt moves to the next host. It ends where the connection is open |
| `<root>.connection.login.timeout` | `15s` | the whole opening of one connection: every host, TLS and authentication, in whole milliseconds. A server that answers each read in time but never finishes opening fails here. It's never derived from how long a caller waits for a pooled connection, since an opening serves the pool |

With `n` the hosts in the URL, and `k` the response timeouts a silent host can spend (2 when `sslmode` is `prefer` or `allow`, which try a host again in the other TLS mode from the same budget, and 1 otherwise), start-up refuses:

1. a connection timeout of at most (n − 1) × k response timeouts, since the last host would be left the driver's floor of 1ms for its TCP connect, which fails on any real network;
2. a login timeout of at most the connection timeout plus n × k response timeouts, the worst case before the last host's own handshake starts.

With the defaults, a URL of up to three hosts passes, or two under `prefer` or `allow`.

Once a connection is open, `NetworkTimeoutOnceOpen` decides how long each read waits: `None` for a migrator, whose migrations may take long, or `Bounded.of(timeout)`. The data source sets it as each connection opens, and ignores `setLoginTimeout`, since a pool would set the login timeout from how long one caller waits.

The driver opens each connection on a virtual thread (`VirtualThreadConnectExecutor`): its own executor would start a platform thread per attempt, which an abandoned attempt keeps until a server that never finishes answering lets go.

## URL query options

The URL's query options are the Postgres JDBC driver's, matched by exact name. Every option the driver has is classified once, and a test fails when the driver gains one nobody classified. An option is accepted only when nothing downstream overrides it, and its value is checked at start-up:

1. `sslmode`, `sslNegotiation`, `channelBinding` and `targetServerType`: one of the driver's choices, exactly;
2. `ssl`, `loadBalanceHosts`, `tcpKeepAlive` and `tcpNoDelay`: `true` or `false`;
3. `hostRecheckSeconds`, `preparedStatementCacheQueries` and `preparedStatementCacheSizeMiB`: a whole number of at least 0;
4. `sslrootcert`, `sslcert` and `sslkey`: a file this process can read; `sslpassword` and `currentSchema`: not empty;
5. `ApplicationName`: not blank, and at most 63 bytes;
6. `options`: server settings as `-c name=value` pairs. A setting the driver or the client overrides, or that does nothing at start-up, is refused naming what to set instead: `TimeZone`, `application_name`, `DateStyle` and `client_encoding` (the driver's start-up parameters win), `search_path` (use `currentSchema`), `statement_timeout` and `idle_in_transaction_session_timeout` (the client sets them on each connection), `transaction_isolation`, `transaction_read_only` and `transaction_deferrable` (use their `default_transaction_…` forms), and `extra_float_digits`.

Every other option is refused, naming why: one the client sets or the pool overrides names the setting that replaces it (`connectTimeout` names `<root>.connection.timeout`, `readOnly` a read-only transaction); one that would point the connection elsewhere or carry credentials, load a class named in configuration, or change how values are encoded is refused for that; and the rest aren't supported yet. R2DBC's names are refused naming the driver's name or the setting that replaces them (`sslMode` names `sslmode`, `maxSize` names `<root>.pool.maximum.size`), and so is R2DBC's `options` form, `name=value;name=value`, showing its `-c` rewrite. Any other name is refused suggesting the nearest accepted one, and so is an option given twice.

## Pinned defaults

The client sets beside the URL's options:

1. `sslmode=disable` when the URL gives neither `sslmode` nor `ssl=true`, as R2DBC did, where the driver alone would try TLS first;
2. `ApplicationName` from the caller's name, unless the URL gives one, so operators see which service holds a session;
3. `logServerErrorDetail=false`, so the server's detail line, which can carry row values, stays out of exception messages; `PSQLException.serverErrorMessage` still has it.
