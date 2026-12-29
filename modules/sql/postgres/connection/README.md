# SQL Postgres Connection

How to connect to Postgres, resolved and checked before anything connects: `PostgresConnectionConfiguration(root).resolve(environment, applicationName, defaultSslMode)` reads it from the environment, and `ResolvedPostgresConnection.of(options, settings, applicationName, defaultSslMode)` builds it from values in code. `defaultSslMode` is the TLS mode when the URL asks for none: whoever uses the connection decides it, a migrator keeping the driver's own `Prefer`. Both refuse every problem at once as a `ConfigurationRefused`. A `ResolvedPostgresConnection` makes the Postgres JDBC driver's data source with `dataSource(networkTimeoutOnceOpen)`, for a client or a migrator, and prints where it connects and its timeouts, never its credentials or the URL's query.

## Settings

Under `<root>`, beside `<root>.connection.url` and the credentials, which `SqlConnectionConfiguration` (`sql-domain`) declares:

| Setting | Default | Meaning |
|---|---|---|
| `<root>.connection.timeout` | `5s` | the TCP connects of one attempt together, in whole seconds: the driver counts one budget from the attempt's start, so time spent on a silent host counts too |
| `<root>.connection.response.timeout` | `2s` | how long each read may stay silent while a host's connection opens (TLS, start-up, authentication), in whole seconds; when it passes, the attempt moves to the next host. It ends where the connection is open |
| `<root>.connection.login.timeout` | `15s` | the whole opening of one connection: every host, TLS and authentication, in whole milliseconds. A server that answers each read in time but never finishes opening fails here. It's never derived from how long a caller waits for a pooled connection, since an opening serves the pool |

With `n` the hosts in the URL, and `k` the response timeouts a silent host can spend (2 when the TLS mode that applies, the URL's or the default, is `prefer` or `allow`, which try a host again in the other TLS mode from the same budget, and 1 otherwise), start-up refuses:

1. a connection timeout of at most (n − 1) × k response timeouts, since the last host would be left the driver's floor of 1ms for its TCP connect, which fails on any real network;
2. a login timeout of at most the connection timeout plus n × k response timeouts, the worst case before the last host's own handshake starts.

With the defaults, a URL of up to three hosts passes, or two under `prefer` or `allow`.

Once a connection is open, `NetworkTimeoutOnceOpen` decides how long each read waits: `None` for a migrator, whose migrations may take long, or `Bounded.of(timeout)`. The data source sets it as each connection opens, and ignores `setLoginTimeout`, since a pool would set the login timeout from how long one caller waits.

The driver opens each connection on a virtual thread (`VirtualThreadConnectExecutor`): its own executor would start a platform thread per attempt, which an abandoned attempt keeps until a server that never finishes answering lets go.

## URL query options

The URL's query options are the Postgres JDBC driver's, and it reads them as they are, checking them as it connects; a name it doesn't know, R2DBC's included, it ignores. Only an option that would break what resolving a connection promises is refused, naming why:

1. `connectTimeout`, `socketTimeout` and `loginTimeout`, set from the timeouts above;
2. `connectExecutor` and `connectExecutorArg`, set so connections open on virtual threads;
3. `PGHOST`, `PGPORT` and `PGDBNAME`, and `host`, `port` and `dbname` however spelt, which would override the URL's hosts and database, which the timeouts are checked against and logs show.
4. `service`, which loads options from a service file that could set the TLS mode or timeouts past these checks.

Options are read as the driver reads them: from the first `?` to the end of the URL, a `#` and what follows included.

The URL starts with `postgresql://` or `postgres://`, as Postgres's own clients read it, and any other scheme is refused. User information in the URL is refused too: the driver would read it as part of the host, so a password there could reach a connection failure's message. Whoever uses the connection refuses what its own use overrides, in its own words.

Some options behave as the driver makes them: the configured credentials win over `user` and `password` in the query; the driver's start-up parameters override `TimeZone`, `DateStyle`, `client_encoding` and `application_name` in `options`, and `currentSchema` overrides its `search_path`; Postgres keeps the first 63 bytes of `ApplicationName`.

## Pinned defaults

Resolving a connection sets beside the URL's options:

1. `sslmode` to the default TLS mode when the URL asks for none: no `sslmode`, and no `ssl` or `ssl=false`, which the driver reads as asking for none;
2. `ApplicationName` from the caller's name, unless the URL gives one, so operators see which service holds a session.

Whoever uses the connection can add its own refusals, worded for its users, with `UrlOptionRefusals` at resolution, and pin driver properties over the URL's with `dataSource(networkTimeoutOnceOpen, pinnedProperties)`: the SQL client (`sql-postgres-access`) pins `logServerErrorDetail=false` and refuses what its pool and its statements on each new connection override.
