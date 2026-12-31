package com.spop.poverlay.sensor.v1legacy

import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Correlates SensorData requests by ID so late replies cannot become new samples. */
internal class SensorDataClient(
    binder: IBinder,
    private val requestTimeoutMillis: Long = 1_500L,
) : AutoCloseable {
    private val remote = Messenger(binder)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<String?>>()
    private val mutex = Mutex()
    private val closed = AtomicBoolean(false)
    private val sessionId = UUID.randomUUID().toString()
    private var sequence = 0L
    private val handler = Handler(Looper.getMainLooper()) { message ->
        if (!closed.get() && message.what == 14) {
            val data = message.data
            val id = data.getString("requestId")
            if (id != null) {
                pending.remove(id)?.complete(data.getString("responseHexString"))
            }
        }
        true
    }
    private val replyMessenger = Messenger(handler)

    suspend fun read(read: SensorDataRead): Float? = readAll(listOf(read))[0]

    /**
     * Queues a round of requests together so the serial worker can service them back-to-back
     * without waiting for an extra Messenger round-trip between each command.
     */
    suspend fun readAll(reads: List<SensorDataRead>): List<Float?> = mutex.withLock {
        check(!closed.get()) { "SensorData client is closed" }
        val inFlight = reads.map { read ->
            val requestId = "$sessionId:${sequence++}"
            val reply = CompletableDeferred<String?>()
            pending[requestId] = reply
            Triple(read, requestId, reply)
        }
        try {
            for ((read, requestId, _) in inFlight) {
                val message = Message.obtain(null, 12).apply {
                    data = Bundle().apply {
                        putString("command", read.command)
                        putString("requestId", requestId)
                    }
                    replyTo = replyMessenger
                }
                remote.send(message)
            }
            val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(requestTimeoutMillis)
            inFlight.map { (read, _, reply) ->
                val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime())
                val hex = if (remainingMs > 0L) withTimeoutOrNull(remainingMs) { reply.await() } else null
                read.decodeResponse(hex)
            }
        } finally {
            for ((_, requestId, reply) in inFlight) {
                pending.remove(requestId)
                reply.cancel()
            }
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            handler.removeCallbacksAndMessages(null)
            pending.values.forEach { it.cancel() }
            pending.clear()
        }
    }
}
