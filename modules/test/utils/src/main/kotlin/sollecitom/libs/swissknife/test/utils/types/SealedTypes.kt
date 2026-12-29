package sollecitom.libs.swissknife.test.utils.types

/**
 * The classes this sealed type's family ends in: its permitted subclasses, each sealed one replaced by its own, walked down to the leaves, so a test can prove it covers every case.
 * It reads the JVM's record of permitted subclasses, which a compiled sealed type carries, so it needs no reflection library; a type that isn't sealed has none.
 */
val Class<*>.sealedLeaves: Set<Class<*>> get() = permittedSubclasses.orEmpty().flatMap { subclass -> if (subclass.isSealed) subclass.sealedLeaves else setOf(subclass) }.toSet()
