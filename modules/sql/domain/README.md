# SQL Domain

SQL connection configuration: `SqlConnectionOptions` holding a scheme-less connection URI, a username and a password, and `SqlConnectionConfiguration` reading them from the environment under a configuration root, with the client's settings (`SqlClientSettings`), each typed and declared with its default:

1. `<root>.connection.timeout` (`5s`): how long opening the TCP connection may take. It doesn't bound TLS or authentication.
2. `<root>.pool.maximum.size` (unset): the most connections the pool holds. Unset here and in the URL, the pool derives it, 10 or the initial size if a customizer or the URL sets a larger one, and the client's settings say so (`PoolMaximumSize.DerivedByThePool`). The pool opens no connection until one is first asked for.
3. `<root>.pool.acquire.timeout` (`10s`): how long a caller waits for a pooled connection. Getting a connection, opening it included, runs under this bound, so a connection timeout longer than it never fires; keep the connection timeout below it.

Durations run from `1ms` to `Int.MAX_VALUE` milliseconds. A connection URL query option that sets one of these (`connectTimeout`, `maxSize`, `maxAcquireTime`, durations in ISO-8601 such as `PT5S`) applies when its setting isn't set, and is refused as setting it twice when it is. Other options, such as `sslmode` or `initialSize`, pass to the driver and the pool untouched. Reading the options, or the client's settings, refuses every problem at once as a `ConfigurationRefused` listing typed `ConfigurationProblem`s. A key under the root that names no setting is reported, by default, or refused, with `UnknownKeys.Refuse`.

A configuration composing this one, such as `PostgresConnectionConfiguration` in `sql-postgres-connection`, reads the connection options with `options(environment, problems)`, which records problems without judging unknown keys, and judges them itself against `keys` and its own, so this configuration never refuses the composer's keys.
