package com.cornetum.loopalarm.core

import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.random.Random

/** Choosing which sound plays, and how loud. */
object Picker {

    data class Candidate(val sound: Sound, val weight: Int, val gainPct: Int)

    /** Sounds that appear in the built-in "All" pool. */
    fun allSounds(state: AppState): List<Sound> = state.sounds.filter {
        it.playable != false && (state.settings.includeSystemInAll || it.source != SoundSource.SYSTEM)
    }

    /** Sounds that appear in the built-in "System" pool. */
    fun systemSounds(state: AppState): List<Sound> =
        state.sounds.filter { it.source == SoundSource.SYSTEM && it.playable != false }

    /** Everything [choice] could play, with weights. Missing or unplayable sounds are left out. */
    fun candidates(state: AppState, choice: SoundChoice): List<Candidate> = when (choice) {
        is SoundChoice.One -> listOfNotNull(state.sound(choice.soundId)?.let { Candidate(it, 1, it.gainPct) })
        is SoundChoice.FromPool -> poolCandidates(state, choice.poolId)
    }

    fun poolCandidates(state: AppState, poolId: String): List<Candidate> = when (poolId) {
        Pools.ALL -> allSounds(state).map { Candidate(it, 1, it.gainPct) }
        Pools.SYSTEM -> systemSounds(state).map { Candidate(it, 1, it.gainPct) }
        else -> state.pool(poolId)?.entries.orEmpty().mapNotNull { e ->
            val s = state.sound(e.soundId) ?: return@mapNotNull null
            if (s.playable == false || e.weight <= 0) null else Candidate(s, e.weight, e.gainPct)
        }
    }

    /**
     * Weighted random choice. If more than one distinct sound is available, the sound that
     * played last time is excluded, so the same tone never plays twice in a row.
     * Returns null when nothing is playable (the caller then uses the built-in sound).
     */
    fun pick(candidates: List<Candidate>, lastSoundId: String?, random: Random = Random.Default): Candidate? {
        if (candidates.isEmpty()) return null
        val distinct = candidates.map { it.sound.id }.toSet()
        val pool = if (distinct.size > 1 && lastSoundId != null) candidates.filter { it.sound.id != lastSoundId } else candidates
        val total = pool.sumOf { it.weight }
        if (total <= 0) return pool.first()
        var r = random.nextInt(total)
        for (c in pool) {
            r -= c.weight
            if (r < 0) return c
        }
        return pool.last()
    }

    /** Chance of each pool line being chosen, in %, ignoring the no-repeat rule. */
    fun chances(entries: List<PoolEntry>): List<Double> {
        val total = entries.sumOf { maxOf(it.weight, 0) }.toDouble()
        return entries.map { if (total == 0.0) 0.0 else maxOf(it.weight, 0) * 100.0 / total }
    }

    /**
     * Splits a gain of 0..200 % into what the player can do itself (volume 0..1) and the extra
     * boost above 100 %, in millibels for Android's LoudnessEnhancer. 200 % = +6 dB = 602 mB.
     */
    fun gainSplit(gainPct: Int): Pair<Float, Int> {
        val g = gainPct.coerceIn(0, 200)
        return if (g <= 100) (g / 100f) to 0
        else 1f to (2000 * log10(g / 100.0)).roundToInt()
    }
}
