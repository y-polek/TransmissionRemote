package net.yupol.transmissionremote.app.transport.deluge

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SerialExecutorTest {
    @Test
    fun runsRequestsInSubmissionOrder() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val serial = SerialExecutor(pool)
            val blocked = CountDownLatch(1)
            val done = CountDownLatch(3)
            val result = mutableListOf<Int>()
            serial.execute { blocked.await(); result.add(1); done.countDown() }
            serial.execute { result.add(2); done.countDown() }
            serial.execute { result.add(3); done.countDown() }
            blocked.countDown()
            assertThat(done.await(5, TimeUnit.SECONDS)).isTrue()
            assertThat(result).containsExactly(1, 2, 3).inOrder()
        } finally {
            pool.shutdownNow()
        }
    }
}
