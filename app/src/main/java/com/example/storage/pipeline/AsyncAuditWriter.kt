package com.example.storage.pipeline

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/**
 * Module 4 Non-Blocking Write Buffer (Storage Latency Guard).
 * - Bounded Channel with BufferOverflow.DROP_OLDEST so hot scanning/execution paths never block.
 * - Flushes in batches of [batchSize] OR every [flushIntervalMs] ms — whichever comes first.
 * - Safe to call [flushRemaining] during graceful service shutdown.
 */
class AsyncAuditWriter<T>(
    private val capacity: Int = 512,
    private val batchSize: Int = 32,
    private val flushIntervalMs: Long = 500L,
    private val persistBatch: suspend (List<T>) -> Unit
) {
    private val channel = Channel<T>(
        capacity = capacity,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private val flushedCounter = AtomicLong(0L)
    private val droppedCounter = AtomicLong(0L)
    private val enqueuedCounter = AtomicLong(0L)

    val flushedCount: Long get() = flushedCounter.get()
    val droppedCount: Long get() = droppedCounter.get()
    val enqueuedCount: Long get() = enqueuedCounter.get()

    /**
     * Non-blocking enqueue so hot market/OCR threads never stall on SQLite I/O.
     */
    fun tryEnqueue(item: T): Boolean {
        val ok = channel.trySend(item).isSuccess
        if (ok) {
            enqueuedCounter.incrementAndGet()
        } else {
            droppedCounter.incrementAndGet()
        }
        return ok
    }

    suspend fun runFlushLoop() {
        val batch = ArrayList<T>(batchSize)
        try {
            while (true) {
                val first = channel.receive()
                batch.add(first)

                while (batch.size < batchSize) {
                    val next = withTimeoutOrNull(flushIntervalMs) {
                        channel.receive()
                    } ?: break
                    batch.add(next)
                }

                if (batch.isNotEmpty()) {
                    persistBatch(batch.toList())
                    flushedCounter.addAndGet(batch.size.toLong())
                    batch.clear()
                }
            }
        } finally {
            if (batch.isNotEmpty()) {
                runCatching {
                    persistBatch(batch.toList())
                    flushedCounter.addAndGet(batch.size.toLong())
                }
                batch.clear()
            }
        }
    }

    /**
     * Drains any buffered items immediately without waiting for timeout.
     * Useful during graceful service teardown.
     */
    suspend fun flushRemaining() {
        val batch = ArrayList<T>(batchSize)
        while (true) {
            val next = channel.tryReceive().getOrNull() ?: break
            batch.add(next)
            if (batch.size >= batchSize) {
                persistBatch(batch.toList())
                flushedCounter.addAndGet(batch.size.toLong())
                batch.clear()
            }
        }
        if (batch.isNotEmpty()) {
            persistBatch(batch.toList())
            flushedCounter.addAndGet(batch.size.toLong())
        }
    }

    fun close() {
        channel.close()
    }
}
