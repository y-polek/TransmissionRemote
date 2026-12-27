package net.yupol.transmissionremote.app.transport.deluge

import java.util.ArrayDeque
import java.util.concurrent.Executor

internal class SerialExecutor(private val executor: Executor) : Executor {
    private val tasks = ArrayDeque<Runnable>()
    private var running = false

    @Synchronized
    override fun execute(command: Runnable) {
        tasks.addLast(command)
        if (!running) scheduleNext()
    }

    @Synchronized
    private fun scheduleNext() {
        val next = tasks.pollFirst()
        if (next == null) {
            running = false
            return
        }
        running = true
        executor.execute {
            try {
                next.run()
            } finally {
                scheduleNext()
            }
        }
    }
}
