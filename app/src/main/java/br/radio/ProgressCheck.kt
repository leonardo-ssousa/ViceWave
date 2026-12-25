package br.radio

import kotlin.math.abs

internal fun compareProgress(
    requested: Int, elapsed: Long, progress: Long, duration: Long,
    sameDevice: Boolean, sameTrack: Boolean, playing: Boolean
): String {
    val expected = requested.toLong() + elapsed
    val prefix = "position_ms=$requested elapsed_ms=$elapsed progress_ms=$progress"
    val skip = when {
        !sameDevice -> "dispositivo diferente ou ausente"
        !sameTrack -> "faixa diferente ou ausente"
        progress < 0 -> "progresso indisponível"
        !playing -> "reprodução pausada"
        duration > 0 && expected >= duration -> "fim da faixa durante a medição"
        else -> null
    }
    if (skip != null) return "$prefix · inconclusivo: $skip"
    val diff = progress - expected
    val result = when {
        abs(diff) <= 2000 -> "compatível"
        abs(progress - elapsed) <= 2000 && requested > 4000 -> "possível início em zero"
        else -> "divergente"
    }
    return "$prefix expected_ms=$expected delta_ms=$diff · $result"
}

internal fun startedAtZero(requested: Int, elapsed: Long, progress: Long, duration: Long): Boolean =
    requested > 4000 && progress >= 0 && abs(progress - elapsed) <= 2000 &&
        requested + elapsed + 2000 < duration
