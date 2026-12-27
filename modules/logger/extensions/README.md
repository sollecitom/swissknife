# Logger Extensions

`Any.logger`: the logger named after an object's class, the same logger the class's own `companion object : Loggable()` uses. It's for shared library code that logs on behalf of the object it acts on, such as `Stoppable.shutdown()` logging under the component it stops.

Depend on it with `implementation` scope only, so it never reaches the compile classpath of a module's consumers: lifecycle types and services keep no logger members of their own.

## Where it binds

Kotlin resolves a plain `logger` against the closest implicit receiver first, and an extension on that receiver wins over a member of a receiver further out. A compile and run probe on Kotlin 2.5.0 (27 December 2026) showed, in a file importing `Any.logger`:

1. Inside a class with `companion object : Loggable()`, plain `logger` is the extension on `this`, not the companion's member. With the default logger factory the two are the same logger, as the factory gives one logger per name; with a companion built on another factory they differ.
2. Inside `apply { }`, `with(x) { }`, `run { }` or any lambda with a receiver, plain `logger` is the extension on that receiver, so it logs under the receiver's class.

So a file importing `Any.logger`:

1. declares no class with its own `Loggable` companion;
2. writes the receiver explicitly (`module.logger`) wherever a lambda with a receiver is in scope, unless logging under that receiver is the point.
