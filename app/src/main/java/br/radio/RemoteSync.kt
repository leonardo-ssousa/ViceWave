package br.radio

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.math.abs

internal data class RemoteSample(val uri: String?, val positionMs: Long, val paused: Boolean)
internal data class RemoteCheck(val expected: RadioSchedule.Slot, val actualMs: Long) {
    val deltaMs get() = actualMs - expected.positionMs
    val synced get() = abs(deltaMs) <= 1500
}

internal interface RemotePlayer {
    suspend fun play(uri: String)
    suspend fun seek(ms: Long)
    suspend fun sample(): RemoteSample
}

// A null result means the slot expired while the player was responding.
internal suspend fun syncRemote(
    player: RemotePlayer,
    uri: String,
    initial: RadioSchedule.Slot,
    current: () -> RadioSchedule.Slot?,
    wait: suspend (Long) -> Unit = { delay(it) }
): RemoteCheck? {
    player.play(uri)
    withTimeout(8000) {
        while (player.sample().uri != uri) wait(200)
    }
    val target = current() ?: return null
    if (target.index != initial.index || target.positionMs < initial.positionMs) return null
    player.seek(target.positionMs.toLong())
    wait(900)
    val first = player.sample()
    wait(1200)
    val last = player.sample()
    val expected = current() ?: return null
    if (expected.index != target.index || expected.positionMs < target.positionMs) return null
    check(first.uri == uri && last.uri == uri) { "O Spotify mudou de faixa" }
    check(!last.paused && last.positionMs > first.positionMs) { "A reprodução não avançou" }
    return RemoteCheck(expected, last.positionMs)
}
