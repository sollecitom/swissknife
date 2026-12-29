package sollecitom.libs.swissknife.web.api.domain.failure

/**
 * A declared reason's stable name on the wire: the namespace of the part that declares it, a dot, and the reason in kebab-case (`http.request-body-too-large`).
 * A name is promised to clients, who word the failure from it, so it never changes once published.
 */
@JvmInline
value class ReasonName(val value: String) {

    init {
        require(value.matches(FORMAT)) { "A reason name is a lowercase namespace, a dot and a kebab-case name, but was '$value'" }
    }

    override fun toString() = value

    private companion object {
        val FORMAT = Regex("[a-z][a-z0-9]*(-[a-z0-9]+)*\\.[a-z][a-z0-9]*(-[a-z0-9]+)*")
    }
}
