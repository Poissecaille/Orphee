package com.orphee.player.audio

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.util.Log
import com.orphee.player.data.AppSettings
import com.orphee.player.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ln

/** Description des bandes de l'égaliseur matériel. Niveaux en millibels. */
data class EqInfo(
    val available: Boolean = false,
    val centersHz: List<Int> = emptyList(),
    val minLevel: Int = -1500,
    val maxLevel: Int = 1500,
    val currentLevels: List<Int> = emptyList(),
    val bassBoostSupported: Boolean = false,
)

/** Préréglages définis en dB à des fréquences de référence, interpolés sur les bandes de l'appareil. */
object EqPresets {
    private val refHz = listOf(60, 230, 910, 3600, 14000)
    val presets: Map<String, List<Float>> = linkedMapOf(
        "Plat" to listOf(0f, 0f, 0f, 0f, 0f),
        "Bass boost" to listOf(6f, 4f, 0f, 0f, 0f),
        "Rock" to listOf(5f, 3f, -1f, 3f, 5f),
        "Pop" to listOf(-1f, 2f, 4f, 2f, -1f),
        "Jazz" to listOf(3f, 1f, -1f, 2f, 4f),
        "Classique" to listOf(4f, 2f, -1f, 2f, 4f),
        "Électro" to listOf(6f, 3f, 0f, 2f, 5f),
        "Hip-hop" to listOf(6f, 4f, 0f, 1f, 2f),
        "Voix" to listOf(-2f, 0f, 4f, 3f, 0f),
        "Acoustique" to listOf(3f, 1f, 1f, 2f, 3f),
        "Chiptune" to listOf(-2f, 0f, 2f, 5f, 3f),
    )
    const val CUSTOM = "Perso"

    fun levelsFor(name: String, centersHz: List<Int>, min: Int, max: Int): List<Int> {
        val db = presets[name] ?: presets.getValue("Plat")
        return centersHz.map { hz ->
            val x = ln(hz.coerceAtLeast(20).toDouble())
            val xs = refHz.map { ln(it.toDouble()) }
            val v = when {
                x <= xs.first() -> db.first().toDouble()
                x >= xs.last() -> db.last().toDouble()
                else -> {
                    val i = xs.indexOfLast { it <= x }
                    val t = (x - xs[i]) / (xs[i + 1] - xs[i])
                    db[i] + (db[i + 1] - db[i]) * t
                }
            }
            (v * 100).toInt().coerceIn(min, max)
        }
    }
}

/** Pilote android.media.audiofx.Equalizer / BassBoost sur la session audio du lecteur. */
class EqualizerController(private val settings: SettingsRepository, private val scope: CoroutineScope) {
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var job: Job? = null
    private val _info = MutableStateFlow(EqInfo())
    val info: StateFlow<EqInfo> = _info.asStateFlow()

    fun attach(audioSessionId: Int) {
        release()
        eq = runCatching { Equalizer(0, audioSessionId) }.onFailure { Log.w(TAG, "Equalizer indisponible", it) }.getOrNull()
        bass = runCatching { BassBoost(0, audioSessionId) }.getOrNull()
        val e = eq
        if (e != null) {
            val range = e.bandLevelRange
            _info.value = EqInfo(
                available = true,
                centersHz = (0 until e.numberOfBands).map { e.getCenterFreq(it.toShort()) / 1000 },
                minLevel = range[0].toInt(),
                maxLevel = range[1].toInt(),
                bassBoostSupported = bass?.strengthSupported == true,
            )
        }
        job = scope.launch {
            settings.settings
                .map { Triple(it.eqEnabled, it.eqPreset, it.eqCustomLevels) to it.bassBoost }
                .distinctUntilChanged()
                .collect { apply(settings.settings.value) }
        }
    }

    /** Niveaux (mB) correspondant aux réglages actuels, pour l'affichage. */
    fun levelsFor(s: AppSettings, info: EqInfo = _info.value): List<Int> =
        if (s.eqPreset == EqPresets.CUSTOM && s.eqCustomLevels.size == info.centersHz.size) s.eqCustomLevels
        else EqPresets.levelsFor(s.eqPreset, info.centersHz, info.minLevel, info.maxLevel)

    private fun apply(s: AppSettings) {
        val e = eq ?: return
        runCatching {
            val levels = levelsFor(s)
            e.enabled = s.eqEnabled
            levels.forEachIndexed { i, lvl ->
                val cur = e.getBandLevel(i.toShort()).toInt()
                if (abs(cur - lvl) > 1) e.setBandLevel(i.toShort(), lvl.toShort())
            }
            _info.value = _info.value.copy(currentLevels = levels)
            bass?.let { b ->
                b.enabled = s.eqEnabled && s.bassBoost > 0
                if (b.strengthSupported) b.setStrength(s.bassBoost.coerceIn(0, 1000).toShort())
            }
        }.onFailure { Log.w(TAG, "Application EQ impossible", it) }
    }

    fun release() {
        job?.cancel()
        runCatching { eq?.release() }
        runCatching { bass?.release() }
        eq = null
        bass = null
    }

    private companion object { const val TAG = "OrpheeEQ" }
}
