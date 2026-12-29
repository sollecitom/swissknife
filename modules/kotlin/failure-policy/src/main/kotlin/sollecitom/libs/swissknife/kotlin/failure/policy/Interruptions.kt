package sollecitom.libs.swissknife.kotlin.failure.policy

// An interruption caught on the thread it was meant for sets that thread's flag again, so whoever runs next on it still sees the request to stop.
internal fun Throwable.keepInterruption() {

    if (this is InterruptedException) {
        Thread.currentThread().interrupt()
    }
}
