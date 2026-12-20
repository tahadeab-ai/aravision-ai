package ai.tahadeab.aravision.feature.scanner

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

// A process-wide writer also orders a newly opened session behind the previous
// session's last edit. A durable transaction is a barrier, never coalesced.
internal class DraftQueue(scope: CoroutineScope, private val debounceMs: Long = 90) {
    private class Request(val edit: Boolean, val action: () -> Unit)
    private val requests = Channel<Request>(Channel.UNLIMITED)
    init {
        scope.launch(Dispatchers.IO) {
            for (first in requests) {
                var current = first
                if (current.edit) {
                    delay(debounceMs)
                    while (current.edit) {
                        val next = requests.tryReceive().getOrNull() ?: break
                        if (!next.edit) current.action()
                        current = next
                    }
                }
                current.action()
            }
        }
    }

    fun edit(write: () -> Unit, failure: () -> Unit) {
        requests.trySend(Request(true) {
            try { write() } catch (_: Exception) { failure() }
        }).getOrThrow()
    }

    suspend fun <T> transaction(block: () -> T): T {
        val result = CompletableDeferred<T>()
        requests.send(Request(false) {
            try { result.complete(block()) }
            catch (error: Throwable) { result.completeExceptionally(error) }
        })
        return result.await()
    }
}

internal val draftQueue = DraftQueue(CoroutineScope(SupervisorJob() + Dispatchers.IO))
