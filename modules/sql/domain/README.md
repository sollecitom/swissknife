# SQL Domain

SQL connection configuration: `SqlConnectionOptions` holding a scheme-less connection URI, a username and a password, and `SqlConnectionConfiguration` reading them from the environment under a configuration root, with the client's connection timeout and pool settings (`SqlClientSettings`; the pool's wait for a free connection is bounded, `10s` by default), each typed and declared with its default. Reading the options, or the client's settings, refuses every problem at once, including a key under the root that names no setting.
