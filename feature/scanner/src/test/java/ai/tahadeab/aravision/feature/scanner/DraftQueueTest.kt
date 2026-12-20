package ai.tahadeab.aravision.feature.scanner

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class DraftQueueTest {
    @Test fun editsCoalesceAndNeverOvertakeRetirement() = runBlocking {
        val scope = CoroutineScope(SupervisorJob())
        try {
            val queue = DraftQueue(scope, 20)
            val history = mutableListOf<Int>()
            val entered = CompletableDeferred<Unit>()
            val release = java.util.concurrent.CountDownLatch(1)
            val blocker = launch { queue.transaction { entered.complete(Unit); release.await() } }
            entered.await()
            repeat(30) { i -> queue.edit({ history.add(i) }, { fail() }) }
            release.countDown()
            queue.transaction { history.add(30) }
            blocker.join()
            assertEquals(listOf(29,30), history)
            queue.edit({ error("disk") }, { history.add(31) })
            assertEquals(31, queue.transaction { history.last() })
        } finally { scope.cancel() }
    }
}
