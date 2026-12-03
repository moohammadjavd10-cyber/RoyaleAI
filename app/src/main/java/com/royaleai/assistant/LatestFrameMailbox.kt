package com.royaleai.assistant

import java.util.concurrent.atomic.AtomicReference

/**
 * Single-slot mailbox: a newly offered value replaces any older pending value.
 * Consumers take the newest value, so slow work never accumulates a stale FIFO queue.
 */
internal class LatestFrameMailbox<T : Any> {
    private val slot = AtomicReference<T?>(null)

    fun offer(value: T) {
        slot.set(value)
    }

    fun takeLatest(): T? = slot.getAndSet(null)

    fun hasPending(): Boolean = slot.get() != null

    fun clear() {
        slot.set(null)
    }
}
