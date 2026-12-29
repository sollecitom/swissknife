# Test Utils

Shared test utilities: assertk assertion extensions, `runTest` coroutine test helpers, parameterized test support, `EqualsAndHashCodeTestSpecification`, standard output capture utilities, and network doubles on loopback (`network`): a `SilentServer` that accepts connections and never answers, and a `LoopbackRelay` in front of a server that can delay, trickle or silence either direction, or cut every connection. `Class.sealedLeaves` lists the classes a sealed family ends in, from the JVM's record of permitted subclasses, so a test can prove it covers every case.
