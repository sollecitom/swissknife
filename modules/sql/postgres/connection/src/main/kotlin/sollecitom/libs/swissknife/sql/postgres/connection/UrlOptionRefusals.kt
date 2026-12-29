package sollecitom.libs.swissknife.sql.postgres.connection

/** The URL query options whoever uses a connection refuses, beside those refused for every user: what its own use overrides, each refusal worded for that user. */
fun interface UrlOptionRefusals {

    /** Why the option called [name], given [value], is refused, or nothing if it isn't. */
    fun reasonFor(name: String, value: String): String?

    companion object {

        /** Refuses nothing beyond what's refused for every user. */
        val none = UrlOptionRefusals { _, _ -> null }
    }
}
