# SQL Domain

SQL connection configuration: `SqlConnectionOptions` holding a scheme-less connection URI, a username and a password, and `SqlConnectionConfiguration` reading them from the environment under a configuration root, with the client's settings (`SqlClientSettings`), each typed and declared with its default:

1. `<root>.connection.timeout` (`5s`): how long opening the TCP connection may take. It doesn't bound TLS or authentication.
2. `<root>.pool.maximum.size` (`10`): the most connections the pool holds. The pool derives its other sizes from it, so it starts with up to 10 connections only when one is first asked for.
3. `<root>.pool.acquire.timeout` (`10s`): how long a caller waits for a pooled connection. Getting a connection, opening it included, runs under this bound, so a connection timeout longer than it never fires; keep the connection timeout below it.

Durations run from `1ms` to `Int.MAX_VALUE` milliseconds. A connection URL query option that sets one of these (`connectTimeout`, `maxSize`, `maxAcquireTime`, durations in ISO-8601 such as `PT5S`) applies when its setting isn't set, and is refused as setting it twice when it is; other options, such as `sslmode`, apply as before. Reading the options, or the client's settings, refuses every problem at once as a `ConfigurationRefused` listing typed `ConfigurationProblem`s. A key under the root that names no setting is reported, by default, or refused, with `UnknownKeys.Refuse`.
