package br.radio

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RemoteSyncTest {
    private val clock = RadioSchedule("", listOf("song" to "artist"), listOf(197000), listOf("id"))
    private var now = 45000L
    private var seek = -1L
    private var delayMs = 0L
    private var frozen = false
    private var oldTrack = true
    private val player = object : RemotePlayer {
        override suspend fun play(uri: String) { now += 350 }
        override suspend fun seek(ms: Long) { seek = ms }
        override suspend fun sample(): RemoteSample {
            val uri = if (oldTrack) "old" else "requested"
            oldTrack = false
            return RemoteSample(uri, if (frozen) seek else now - delayMs, false)
        }
    }
    private fun checkSync() = runBlocking {
        syncRemote(player, "requested", clock.at(now)!!, { clock.at(now) }, { now += it })
    }
    @Test fun waitsForCorrectTrackAndRecalculatesSeek() {
        val result = checkSync()!!
        assertEquals(45550L, seek)
        assertTrue(result.synced)
        assertEquals(0L, result.deltaMs)
    }
    @Test fun detectsDrift() {
        delayMs = 2200
        assertFalse(checkSync()!!.synced)
    }
    @Test fun stalePlaybackIsNotSuccess() {
        frozen = true
        assertThrows(IllegalStateException::class.java) { checkSync() }
    }
    @Test fun avoidsSeekingExpiredSlotEvenWhenSameTrackRepeats() {
        now = 196900
        assertNull(checkSync())
        assertEquals(-1L, seek)
    }
}
