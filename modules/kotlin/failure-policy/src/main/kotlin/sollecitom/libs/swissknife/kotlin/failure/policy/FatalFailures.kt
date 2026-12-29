package sollecitom.libs.swissknife.kotlin.failure.policy

// The runtime's own fatal failures, which no caller can handle: running out of memory or stack, and classes that can't link.
internal val Throwable.isFatal: Boolean get() = this is VirtualMachineError || this is LinkageError
