package sollecitom.libs.swissknife.logger.test.utils

import assertk.Assert
import assertk.assertions.support.expected
import assertk.assertions.support.show
import sollecitom.libs.swissknife.logger.core.LogEntry

/** Asserts that there are as many entries as [fragments], and that each entry's message contains the fragment in the same position, so a reworded message still passes as long as it names the same facts. */
fun Assert<List<LogEntry>>.hasMessagesContaining(vararg fragments: String) = given { entries ->

    val messages = entries.map(LogEntry::message)
    if (messages.size == fragments.size && messages.zip(fragments).all { (message, fragment) -> fragment in message }) {
        return@given
    }
    expected("messages containing ${show(fragments.toList())}, in this order, but were ${show(messages)}")
}
