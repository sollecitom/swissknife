package sollecitom.libs.swissknife.messaging.domain.topic

/** Marks keeping topics of a kind this version doesn't know: such a topic is only for reading another message's lineage, and producing to or consuming from it is refused. */
@RequiresOptIn(message = "A topic of an unrecognised kind is only for reading another message's lineage: producing to or consuming from it is refused.", level = RequiresOptIn.Level.ERROR)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
annotation class KeepsUnrecognisedTopicKinds
