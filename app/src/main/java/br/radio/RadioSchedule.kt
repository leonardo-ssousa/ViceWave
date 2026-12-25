package br.radio

import kotlin.random.Random

/** Relógio virtual independente de fuso horário, reinícios e trocas de estação. */
internal class RadioSchedule(stationId: String, tracks: List<Pair<String, String>>, durationsMs: List<Int>, trackIds: List<String>) {
    data class Slot(val index: Int, val positionMs: Int, val durationMs: Int)

    private val seed = stationId.hashCode().toLong() * 1_000_003L
    // Estime apenas as durações ausentes ou inválidas.
    private val durations = tracks.mapIndexed { index, (title, artist) ->
        durationsMs.getOrNull(index)?.takeIf { it > 0 } ?: (150 + "$artist/$title".hashCode().mod(121)) * 1000
    }
    // Preserve os índices originais usados pelo catálogo e pelo áudio local.
    val eligible = tracks.indices.filter { !trackIds.getOrNull(it).isNullOrBlank() }
    private val cycleMs = eligible.sumOf { durations[it].toLong() }
    private var cachedCycle: Long? = null
    private var order = emptyList<Int>()

    private fun shuffled(cycle: Long) = eligible.shuffled(Random(seed + cycle))

    private fun sequence(cycle: Long): List<Int> {
        if (eligible.size <= 2) return eligible
        val next = shuffled(cycle).toMutableList()
        // Trocar os dois primeiros preserva o último, inclusive no ciclo anterior.
        if (next.first() == shuffled(cycle - 1).last()) {
            java.util.Collections.swap(next, 0, 1)
        }
        return next
    }

    @Synchronized
    fun at(nowMs: Long = System.currentTimeMillis()): Slot? {
        if (cycleMs == 0L) return null
        val elapsed = nowMs + seed.mod(cycleMs)
        val cycle = elapsed.floorDiv(cycleMs)
        if (cycle != cachedCycle) {
            order = sequence(cycle)
            cachedCycle = cycle
        }
        var offset = elapsed.mod(cycleMs)
        for (index in order) {
            val duration = durations[index]
            if (offset < duration) return Slot(index, offset.toInt(), duration)
            offset -= duration
        }
        error("Posição fora do ciclo")
    }
}

internal fun radioTime(ms: Int): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

