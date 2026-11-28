package com.orphee.player.glyph

import android.content.Context
import android.os.Build
import android.util.Log
import com.orphee.player.audio.AudioAnalyzer
import com.orphee.player.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Fait réagir l'interface Glyph des téléphones Nothing à la musique.
 *
 * Le SDK Glyph (« Ketchum ») n'est pas publié sur Maven : il est téléchargé par la CI dans app/libs
 * et appelé par réflexion, ce qui permet à l'app de fonctionner normalement sans lui.
 * - Glyph Matrix (Phone 3 & co) : mini-égaliseur 25×25.
 * - Glyph classique (LED/segments) : nombre de canaux allumés proportionnel à l'intensité.
 */
class GlyphController(
    private val context: Context,
    private val analyzer: AudioAnalyzer,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val _status = MutableStateFlow(if (sdkPresent()) "Inactif" else "SDK Glyph absent de cette version")
    val status: StateFlow<String> = _status.asStateFlow()

    private val playing = MutableStateFlow(false)
    private var loop: Job? = null
    private var backend: Backend? = null

    init {
        scope.launch {
            combine(settings.settings.map { it.glyphEnabled }.distinctUntilChanged(), playing) { en, pl -> en && pl }
                .distinctUntilChanged()
                .collect { active -> if (active) start() else stop() }
        }
    }

    fun setPlaying(isPlaying: Boolean) { playing.value = isPlaying }

    private fun sdkPresent() = runCatching { Class.forName(KETCHUM + "GlyphManager") }.isSuccess ||
        runCatching { Class.forName(KETCHUM + "GlyphMatrixManager") }.isSuccess

    private fun start() {
        if (loop?.isActive == true) return
        if (!sdkPresent()) { _status.value = "SDK Glyph absent de cette version"; return }
        loop = scope.launch(Dispatchers.Default) {
            val b = runCatching { connect() }.onFailure { Log.w(TAG, "Glyph", it) }.getOrNull()
            if (b == null) { _status.value = "Connexion Glyph impossible (mode debug activé ?)"; return@launch }
            backend = b
            _status.value = "Actif : ${b.name}"
            val bars = FloatArray(MATRIX_BARS)
            var smoothEnergy = 0f
            while (isActive) {
                val frame = analyzer.latest()
                if (frame != null) {
                    smoothEnergy = max(frame.bass * 0.7f + frame.energy * 0.6f, smoothEnergy * 0.8f)
                    AudioAnalyzer.resample(frame.bands, MATRIX_BARS, bars)
                } else {
                    smoothEnergy *= 0.8f
                    for (i in bars.indices) bars[i] *= 0.8f
                }
                runCatching { b.render(smoothEnergy.coerceIn(0f, 1f), bars) }
                    .onFailure { _status.value = "Erreur Glyph : ${it.cause?.message ?: it.message}" }
                delay(b.frameDelayMs)
            }
        }
    }

    private fun stop() {
        loop?.cancel()
        loop = null
        backend?.let { b -> runCatching { b.close() } }
        backend = null
        if (sdkPresent()) _status.value = "Inactif"
    }

    // ---------- Réflexion ----------

    private interface Backend {
        val name: String
        val frameDelayMs: Long
        fun render(energy: Float, bars: FloatArray)
        fun close()
    }

    private suspend fun connect(): Backend? {
        val device = detectDevice()
        return connectMatrix(device) ?: connectClassic(device)
    }

    /** Détecte le code appareil via com.nothing.ketchum.Common.isXXXXX() puis Glyph.DEVICE_XXXXX. */
    private fun detectDevice(): String? {
        val common = runCatching { Class.forName(KETCHUM + "Common") }.getOrNull()
        val glyph = runCatching { Class.forName(KETCHUM + "Glyph") }.getOrNull()
        val code = common?.methods
            ?.filter { it.name.matches(Regex("is\\d{5}")) && it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType }
            ?.firstOrNull { runCatching { it.invoke(null) as Boolean }.getOrDefault(false) }
            ?.name?.removePrefix("is")
        if (code != null) {
            val field = runCatching { glyph?.getField("DEVICE_$code")?.get(null) as? String }.getOrNull()
            return field ?: code
        }
        Log.i(TAG, "Appareil non reconnu par le SDK (${Build.MODEL})")
        return null
    }

    private fun <T> callback(iface: Class<*>, onConnected: () -> T): Any =
        Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, m, _ ->
            if (m.name == "onServiceConnected") onConnected()
            when (m.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                else -> null
            }
        }

    private suspend fun awaitConnected(flag: MutableStateFlow<Boolean>): Boolean {
        repeat(30) { if (flag.value) return true; delay(100) }
        return flag.value
    }

    private fun Class<*>.method(name: String, vararg types: Class<*>): Method? =
        runCatching { getMethod(name, *types) }.getOrNull()

    private suspend fun connectMatrix(device: String?): Backend? {
        val cls = runCatching { Class.forName(KETCHUM + "GlyphMatrixManager") }.getOrNull() ?: return null
        val cbIface = runCatching { Class.forName(KETCHUM + "GlyphMatrixManager\$Callback") }.getOrNull() ?: return null
        val manager = cls.method("getInstance", Context::class.java)?.invoke(null, context) ?: return null
        val connected = MutableStateFlow(false)
        val init = cls.method("init", cbIface) ?: return null
        init.invoke(manager, callback(cbIface) { connected.value = true })
        if (!awaitConnected(connected)) return null
        if (device != null) runCatching { cls.method("register", String::class.java)?.invoke(manager, device) }
        val setFrame = cls.method("setAppMatrixFrame", IntArray::class.java)
            ?: cls.method("setMatrixFrame", IntArray::class.java) ?: return null
        return object : Backend {
            override val name = "Glyph Matrix"
            override val frameDelayMs = 50L
            private val pixels = IntArray(MATRIX * MATRIX)
            override fun render(energy: Float, bars: FloatArray) {
                pixels.fill(0)
                // 12 barres de 2 px séparées d'1 px, centrées sur 25 colonnes ; hauteur sur 25 lignes
                for (b in 0 until MATRIX_BARS) {
                    val h = (bars[b] * MATRIX).roundToInt().coerceIn(0, MATRIX)
                    for (dx in 0..1) {
                        val x = 1 + b * 2 + dx
                        if (x >= MATRIX) continue
                        for (y in 0 until h) {
                            val row = MATRIX - 1 - y
                            val bright = (MAX_BRIGHTNESS * (0.35f + 0.65f * y / MATRIX)).toInt()
                            pixels[row * MATRIX + x] = bright
                        }
                    }
                }
                setFrame.invoke(manager, pixels)
            }
            override fun close() {
                runCatching { cls.method("closeAppMatrix")?.invoke(manager) }
                runCatching { cls.method("turnOff")?.invoke(manager) }
                runCatching { cls.method("unInit")?.invoke(manager) }
            }
        }
    }

    private suspend fun connectClassic(device: String?): Backend? {
        val cls = runCatching { Class.forName(KETCHUM + "GlyphManager") }.getOrNull() ?: return null
        val cbIface = runCatching { Class.forName(KETCHUM + "GlyphManager\$Callback") }.getOrNull() ?: return null
        val manager = cls.method("getInstance", Context::class.java)?.invoke(null, context) ?: return null
        val connected = MutableStateFlow(false)
        val init = cls.method("init", cbIface) ?: return null
        init.invoke(manager, callback(cbIface) { connected.value = true })
        if (!awaitConnected(connected)) return null
        if (device != null) cls.method("register", String::class.java)?.invoke(manager, device)
        else cls.method("register")?.invoke(manager)
        cls.method("openSession")?.invoke(manager)
        val builderGetter = cls.method("getGlyphFrameBuilder") ?: return null
        val frameCls = runCatching { Class.forName(KETCHUM + "GlyphFrame") }.getOrNull() ?: return null
        val toggle = cls.method("toggle", frameCls) ?: return null
        val turnOff = cls.method("turnOff")
        val channels = CHANNELS[device?.filter { it.isDigit() }] ?: 10
        return object : Backend {
            override val name = "Glyph ($channels canaux)"
            override val frameDelayMs = 70L
            private var lastLit = -1
            override fun render(energy: Float, bars: FloatArray) {
                val lit = (energy * channels).roundToInt().coerceIn(0, channels)
                if (lit == lastLit) return
                lastLit = lit
                if (lit == 0) { turnOff?.invoke(manager); return }
                var builder = builderGetter.invoke(manager)
                val buildChannel = builder.javaClass.getMethod("buildChannel", Int::class.javaPrimitiveType)
                for (c in 0 until lit) builder = buildChannel.invoke(builder, c)
                val frame = builder.javaClass.getMethod("build").invoke(builder)
                toggle.invoke(manager, frame)
            }
            override fun close() {
                runCatching { turnOff?.invoke(manager) }
                runCatching { cls.method("closeSession")?.invoke(manager) }
                runCatching { cls.method("unInit")?.invoke(manager) }
            }
        }
    }

    private companion object {
        const val TAG = "OrpheeGlyph"
        const val KETCHUM = "com.nothing.ketchum."
        const val MATRIX = 25
        const val MATRIX_BARS = 12
        const val MAX_BRIGHTNESS = 2047
        /** Nombre de canaux adressables connus par appareil (codes du SDK). */
        val CHANNELS = mapOf("20111" to 15, "22111" to 33, "23111" to 26, "23113" to 26, "24111" to 36)
    }
}

