package sollecitom.libs.swissknife.core.utils

/** The generators of random values, time and unique IDs, combined. Use [Generators.from] to create one. */
interface Generators : RandomGenerator, TimeGenerator, UniqueIdGenerator {

    companion object
}

