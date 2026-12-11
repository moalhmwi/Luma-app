package com.lumacontrol.ble

import com.lumacontrol.protocol.MagicLanternProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BleCommandQueueTest {
    @Test
    fun streamsIntermediateValuesAtTheConfiguredIntervalAndCoalescesTheRest() = runTest {
        val writes = mutableListOf<Pair<Long, Int>>()
        val queue = newQueue(interval = 75)
        fun request(level: Int) = queue.brightness(BleCommand { writes += testScheduler.currentTime to level })

        request(10)
        runCurrent()
        advanceTimeBy(20)
        request(20)
        runCurrent()
        request(35)
        advanceTimeBy(54)
        runCurrent()
        assertEquals(listOf(0L to 10), writes)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(0L to 10, 75L to 35), writes)

        request(70)
        runCurrent()
        request(86) // Gesture ends. No further requests are submitted to flush this value.
        advanceTimeBy(75)
        runCurrent()
        assertEquals(listOf(0L to 10, 75L to 35, 150L to 86), writes)
    }

    @Test
    fun finalBrightnessSurvivesAnInFlightWrite() = runTest {
        val transport = MockBleTransport()
        val gattCallback = CompletableDeferred<Unit>()
        val queue = newQueue()
        queue.brightness(BleCommand {
            transport.write(MagicLanternProtocol.brightness(18))
            gattCallback.await()
        })
        runCurrent()
        for (level in 19..100) {
            queue.brightness(BleCommand { transport.write(MagicLanternProtocol.brightness(level)) })
        }
        advanceTimeBy(300)
        runCurrent()
        assertEquals(1, transport.writes.size)
        gattCallback.complete(Unit)
        runCurrent()
        advanceTimeBy(65)
        runCurrent()
        assertEquals(2, transport.writes.size)
        assertArrayEquals(MagicLanternProtocol.brightness(100), transport.writes.last())
    }

    @Test
    fun failedCommandDoesNotDropTheFinalBrightnessOrStopTheWriter() = runTest {
        val failures = mutableListOf<String?>()
        val queue = newQueue(onFailure = { failures += it.message })
        val transport = MockBleTransport()
        queue.brightness(BleCommand { error("GATT write rejected") })
        runCurrent()
        queue.brightness(BleCommand { transport.write(MagicLanternProtocol.brightness(57)) })
        advanceTimeBy(65)
        runCurrent()
        assertEquals(listOf("GATT write rejected"), failures)
        assertArrayEquals(MagicLanternProtocol.brightness(57), transport.writes.single())
    }

    @Test
    fun discreteCommandsUseABoundedFifoAndCannotRunConcurrently() = runTest {
        val completed = mutableListOf<Int>()
        val running = CompletableDeferred<Unit>()
        val queue = newQueue()
        assertTrue(queue.action(BleCommand { running.await(); completed += 0 }))
        runCurrent()
        repeat(8) { index -> assertTrue(queue.action(BleCommand { completed += index + 1 })) }
        assertFalse(queue.action(BleCommand { completed += 9 }))
        advanceTimeBy(1000)
        runCurrent()
        assertTrue(completed.isEmpty())
        running.complete(Unit)
        runCurrent()
        advanceTimeBy(65 * 8L)
        runCurrent()
        assertEquals((0..8).toList(), completed)
    }

    @Test
    fun mockTransportOwnsItsPacketCopies() = runTest {
        val transport = MockBleTransport()
        val packet = byteArrayOf(1, 2, 3)
        transport.write(packet)
        packet[0] = 42
        transport.writes.single()[1] = 42
        assertArrayEquals(byteArrayOf(1, 2, 3), transport.writes.single())
    }

    private fun TestScope.newQueue(interval: Long = 65, onFailure: (Exception) -> Unit = { throw it }) =
        BleCommandQueue(backgroundScope, { interval }, { testScheduler.currentTime }, onFailure)
}
