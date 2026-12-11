package com.lumacontrol.ble

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select

data class BleCommand(val run: suspend () -> Unit)

/** One writer. A single pending brightness slot and a small FIFO for discrete actions. */
class BleCommandQueue(
    scope: CoroutineScope,
    intervalMs: () -> Long,
    private val clock: () -> Long,
    onFailure: (Exception) -> Unit
) {
    private val brightness = Channel<BleCommand>(Channel.CONFLATED)
    private val actions = Channel<BleCommand>(8)

    init {
        scope.launch {
            var nextWrite = clock()
            while (true) {
                val (isBrightness, first) = select {
                    actions.onReceive { false to it }
                    brightness.onReceive { true to it }
                }
                delay((nextWrite - clock()).coerceAtLeast(0))
                val command = if (isBrightness) brightness.tryReceive().getOrNull() ?: first else first
                try {
                    command.run()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onFailure(e)
                }
                nextWrite = clock() + intervalMs().coerceIn(50, 500)
            }
        }
    }

    fun brightness(command: BleCommand) { brightness.trySend(command) }
    fun action(command: BleCommand): Boolean = actions.trySend(command).isSuccess

    fun clearPending() {
        while (brightness.tryReceive().isSuccess) Unit
        while (actions.tryReceive().isSuccess) Unit
    }
}

interface BleTransport {
    suspend fun write(bytes: ByteArray)
}

class MockBleTransport : BleTransport {
    private val frames = mutableListOf<ByteArray>()
    val writes: List<ByteArray> get() = frames.map { it.copyOf() }
    override suspend fun write(bytes: ByteArray) { frames += bytes.copyOf() }
}
