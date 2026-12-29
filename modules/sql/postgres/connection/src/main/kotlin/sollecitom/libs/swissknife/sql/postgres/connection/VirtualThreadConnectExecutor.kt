package sollecitom.libs.swissknife.sql.postgres.connection

import java.util.concurrent.Executor

/**
 * Runs each connection attempt the Postgres driver hands it on a virtual thread of its own, as the driver's `connectExecutor`, which the driver creates by class name.
 * With a login timeout set, the driver's own executor starts a platform thread per attempt, and a platform thread blocked reading from a server that never finishes answering can't be interrupted,
 * so each attempt the driver gives up on would keep its thread and socket until the server answers or the connection drops; a virtual thread's read ends when the driver gives up.
 */
class VirtualThreadConnectExecutor : Executor {

    override fun execute(command: Runnable) {

        Thread.ofVirtual().name(THREAD_NAME).start(command)
    }

    companion object {

        /** The name of each thread a connection attempt runs on. */
        const val THREAD_NAME = "postgres-connection-attempt"
    }
}
