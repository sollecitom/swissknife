package sollecitom.libs.swissknife.configuration.domain

/**
 * How a declarer of settings treats a key under its root that names none of them, decided by that declarer for its own root.
 * Choose [Refuse] for a root only this product uses; [Report] for a root other software also sets, such as a name orchestrators and client libraries share.
 */
sealed interface UnknownKeys {

    /** Refuses the configuration, naming each such key with every other problem. */
    data object Refuse : UnknownKeys

    /** Starts, logging one warning naming each such key. */
    data object Report : UnknownKeys
}
