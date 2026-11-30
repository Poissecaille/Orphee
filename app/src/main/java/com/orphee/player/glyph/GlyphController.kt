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
 * - Glyph Matrix (Phone 3, Phone (4a) Pro…) : motifs au choix (voir GlyphPatterns.kt).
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

    /** Allume tout le Glyph 2 s, même sans lecture, pour vérifier la connexion. */
    fun test() {
        if (!sdkPresent()) { _status.value = "SDK Glyph absent de cette version"; return }
        scope.launch(Dispatchers.Default) {
            val existing = backend?.takeIf { it.alive }
            val b = existing ?: connectWithRetry(attempts = 2) ?: return@launch
            _status.value = "Test : ${b.name}"
            runCatching { b.test() }.onFailure { _status.value = "Erreur Glyph : ${it.cause?.message ?: it.message}" }
            delay(2000)
            if (existing == null) runCatching { b.close() }
            if (_status.value.startsWith("Test")) _status.value = if (existing == null) "Test réussi : ${b.name}" else "Actif : ${b.name}"
        }
    }

    /** Coupe puis relance la connexion (bouton « Reconnecter »). */
    fun reconnect() {
        stop()
        if (settings.settings.value.glyphEnabled && playing.value) start()
        else _status.value = if (settings.settings.value.glyphEnabled) "En attente de lecture" else "Inactif"
    }

    private fun sdkPresent() = runCatching { Class.forName(KETCHUM + "GlyphManager") }.isSuccess ||
        runCatching { Class.forName(KETCHUM + "GlyphMatrixManager") }.isSuccess

    /** Connexion avec plusieurs essais (le service Nothing met parfois du temps à répondre). */
    private suspend fun connectWithRetry(attempts: Int): Backend? {
        repeat(attempts) { i ->
            val b = runCatching { connect() }.onFailure {
                Log.w(TAG, "Glyph", it)
                _status.value = "Erreur Glyph : ${it.cause?.message ?: it.message}"
            }.getOrNull()
            if (b != null) return b
            // refus explicite ou modèle inconnu : inutile d'insister
            if (_status.value.startsWith("Modèle") || _status.value.startsWith("Glyph refusé")) return null
            if (i < attempts - 1) delay(1500L * (i + 1))
        }
        return null
    }

    private fun start() {
        if (loop?.isActive == true) return
        if (!sdkPresent()) { _status.value = "SDK Glyph absent de cette version"; return }
        loop = scope.launch(Dispatchers.Default) {
            var failures = 0
            // Boucle de vie : (re)connexion automatique tant que le Glyph doit être actif
            while (isActive) {
                _status.value = if (failures == 0) "Connexion…" else "Reconnexion… (essai ${failures + 1})"
                val b = connectWithRetry(attempts = 3)
                if (b == null) {
                    failures++
                    if (_status.value.startsWith("Modèle") || _status.value.startsWith("Glyph refusé")) return@launch
                    val wait = (5_000L * failures).coerceAtMost(30_000L)
                    _status.value = "Service Glyph injoignable, nouvel essai dans ${wait / 1000} s"
                    delay(wait)
                    continue
                }
                failures = 0
                backend = b
                _status.value = "Actif : ${b.name}"
                try {
                    renderLoop(b)
                } finally {
                    runCatching { b.close() }
                    backend = null
                }
                if (isActive) {
                    _status.value = "Connexion Glyph perdue, reconnexion…"
                    delay(1_000)
                }
            }
        }
    }

    /** Affiche les images tant que la connexion est vivante ; rend la main si elle tombe. */
    private suspend fun kotlinx.coroutines.CoroutineScope.renderLoop(b: Backend) {
        val signal = GlyphSignal()
        var patternId = ""
        var pattern: GlyphPattern? = null
        val n = b.matrixSize
        val frame = FloatArray(max(1, n * n))
        var last = System.nanoTime()
        var errors = 0
        while (isActive && b.alive) {
            val cfg = settings.settings.value
            if (cfg.glyphPattern != patternId) { patternId = cfg.glyphPattern; pattern = GlyphPattern.create(patternId) }
            val now = System.nanoTime()
            val dt = ((now - last) / 1e9f).coerceIn(0.005f, 0.2f)
            last = now
            val inp = signal.update(analyzer.latest(), dt, cfg.glyphSensitivity / 100f, demo = false)
            val bright = cfg.glyphBrightness / 100f
            val ok = runCatching {
                if (n > 0) {
                    pattern!!.render(inp, frame, n)
                    b.showMatrix(frame, bright)
                } else {
                    b.showLevel((inp.bass * 0.6f + inp.energy * 0.7f).coerceIn(0f, 1f))
                }
            }.onFailure { Log.w(TAG, "frame", it) }.isSuccess
            errors = if (ok) 0 else errors + 1
            if (errors >= 10) return // le service ne répond plus : on se reconnecte
            delay((1000L / cfg.glyphFps.coerceIn(5, 40)).coerceAtLeast(b.minFrameDelayMs))
        }
    }

    private fun stop() {
        loop?.cancel()
        loop = null
        backend?.let { b -> runCatching { b.close() } }
        backend = null
        if (sdkPresent()) _status.value = if (settings.settings.value.glyphEnabled) "En attente de lecture" else "Inactif"
    }

    // ---------- Réflexion ----------

    private interface Backend {
        val name: String
        /** Côté de la matrice (0 = Glyph classique à canaux). */
        val matrixSize: Int
        val minFrameDelayMs: Long
        /** Faux dès que le service signale une déconnexion. */
        val alive: Boolean
        fun showMatrix(values: FloatArray, brightness: Float) {}
        fun showLevel(level: Float) {}
        fun test()
        fun close()
    }

    private val _matrixSize = MutableStateFlow(runCatching {
        Class.forName(KETCHUM + "Common").getMethod("getDeviceMatrixLength").invoke(null) as Int
    }.getOrDefault(0))
    /** Taille de la matrice détectée (0 si aucune), pour l'aperçu dans l'app. */
    val matrixSize: StateFlow<Int> = _matrixSize.asStateFlow()

    private suspend fun connect(): Backend? {
        val detected = detectDevice()
        if (detected == null) {
            _status.value = "Modèle non reconnu par le SDK Glyph (${Build.MODEL})"
            return null
        }
        val (code, device) = detected
        val n = matrixLength()
        return if (n > 0) connectMatrix(device, n, code) else connectClassic(device, code)
    }

    /**
     * Détecte l'appareil via com.nothing.ketchum.Common.isXXXXX[p]() puis Glyph.DEVICE_XXXXX[p].
     * Les variantes « p » (ex. 25111p = Phone (4a) Pro, avec matrice) sont testées en premier.
     */
    private fun detectDevice(): Pair<String, String>? {
        val common = runCatching { Class.forName(KETCHUM + "Common") }.getOrNull() ?: return null
        val glyph = runCatching { Class.forName(KETCHUM + "Glyph") }.getOrNull()
        val candidates = common.methods
            .filter { it.name.matches(Regex("is\\d{5}[a-z]?")) && it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType }
            .sortedByDescending { it.name.length }
        val hit = candidates.firstOrNull { runCatching { it.invoke(null) as Boolean }.getOrDefault(false) }
        if (hit == null) {
            Log.i(TAG, "Appareil non reconnu par le SDK (${Build.MODEL})")
            return null
        }
        val code = hit.name.removePrefix("is")
        val device = runCatching { glyph?.getField("DEVICE_$code")?.get(null) as? String }.getOrNull() ?: code
        return code to device
    }

    private fun matrixLength(): Int = runCatching {
        Class.forName(KETCHUM + "Common").getMethod("getDeviceMatrixLength").invoke(null) as Int
    }.getOrDefault(0)

    private fun callback(iface: Class<*>, flag: MutableStateFlow<Boolean>): Any =
        Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, m, _ ->
            when (m.name) {
                "onServiceConnected" -> flag.value = true
                "onServiceDisconnected" -> flag.value = false
            }
            when (m.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                else -> null
            }
        }

    private suspend fun awaitConnected(flag: MutableStateFlow<Boolean>): Boolean {
        repeat(80) { if (flag.value) return true; delay(100) } // jusqu'à 8 s
        return flag.value
    }

    private fun Class<*>.method(name: String, vararg types: Class<*>): Method? =
        runCatching { getMethod(name, *types) }.getOrNull()

    private suspend fun connectMatrix(device: String, size: Int, code: String): Backend? {
        val cls = runCatching { Class.forName(KETCHUM + "GlyphMatrixManager") }.getOrNull() ?: return null
        val cbIface = runCatching { Class.forName(KETCHUM + "GlyphMatrixManager\$Callback") }.getOrNull() ?: return null
        val manager = cls.method("getInstance", Context::class.java)?.invoke(null, context) ?: return null
        val connected = MutableStateFlow(false)
        val init = cls.method("init", cbIface) ?: return null
        val unInit = { runCatching { cls.method("unInit")?.invoke(manager) } }
        // repart d'un état propre : un init précédent resté à moitié ouvert bloque le rappel de connexion
        unInit()
        init.invoke(manager, callback(cbIface, connected))
        if (!awaitConnected(connected)) { unInit(); _status.value = "Service Glyph injoignable"; return null }
        val ok = runCatching { cls.method("register", String::class.java)?.invoke(manager, device) as? Boolean }.getOrNull()
        if (ok == false) { unInit(); _status.value = "Glyph refusé (mode debug activé ? clé)"; return null }
        runCatching { cls.method("setGlyphMatrixTimeout", Boolean::class.javaPrimitiveType!!)?.invoke(manager, false) }
        val setFrame = cls.method("setAppMatrixFrame", IntArray::class.java)
            ?: cls.method("setMatrixFrame", IntArray::class.java) ?: return null
        return object : Backend {
            override val name = "Glyph Matrix ${size}×$size ($code)"
            override val matrixSize = size
            override val alive get() = connected.value
            override val minFrameDelayMs = 25L
            private val pixels = IntArray(size * size)
            override fun showMatrix(values: FloatArray, brightness: Float) {
                for (i in pixels.indices) pixels[i] = (values[i].coerceIn(0f, 1f) * brightness * MAX_BRIGHTNESS).toInt()
                setFrame.invoke(manager, pixels)
            }
            override fun test() {
                setFrame.invoke(manager, IntArray(size * size) { MAX_BRIGHTNESS })
            }
            override fun close() {
                runCatching { cls.method("closeAppMatrix")?.invoke(manager) }
                runCatching { cls.method("turnOff")?.invoke(manager) }
                runCatching { cls.method("unInit")?.invoke(manager) }
            }
        }
    }

    private suspend fun connectClassic(device: String, code: String): Backend? {
        val cls = runCatching { Class.forName(KETCHUM + "GlyphManager") }.getOrNull() ?: return null
        val cbIface = runCatching { Class.forName(KETCHUM + "GlyphManager\$Callback") }.getOrNull() ?: return null
        val manager = cls.method("getInstance", Context::class.java)?.invoke(null, context) ?: return null
        val connected = MutableStateFlow(false)
        val init = cls.method("init", cbIface) ?: return null
        val unInit = { runCatching { cls.method("unInit")?.invoke(manager) } }
        unInit()
        init.invoke(manager, callback(cbIface, connected))
        if (!awaitConnected(connected)) { unInit(); _status.value = "Service Glyph injoignable"; return null }
        val ok = cls.method("register", String::class.java)?.invoke(manager, device) as? Boolean
        if (ok == false) { unInit(); _status.value = "Glyph refusé (mode debug activé ? clé)"; return null }
        cls.method("openSession")?.invoke(manager)
        val builderGetter = cls.method("getGlyphFrameBuilder") ?: return null
        val frameCls = runCatching { Class.forName(KETCHUM + "GlyphFrame") }.getOrNull() ?: return null
        val toggle = cls.method("toggle", frameCls) ?: return null
        val turnOff = cls.method("turnOff")
        val channels = CHANNELS[code] ?: 6
        return object : Backend {
            override val name = "Glyph $code ($channels canaux)"
            override val matrixSize = 0
            override val alive get() = connected.value
            override val minFrameDelayMs = 70L
            private var lastLit = -1
            override fun showLevel(level: Float) {
                val lit = (level * channels).roundToInt().coerceIn(0, channels)
                if (lit == lastLit) return
                lastLit = lit
                if (lit == 0) { turnOff?.invoke(manager); return }
                var builder = builderGetter.invoke(manager)
                val buildChannel = builder.javaClass.getMethod("buildChannel", Int::class.javaPrimitiveType)
                for (c in 0 until lit) builder = buildChannel.invoke(builder, c)
                val frame = builder.javaClass.getMethod("build").invoke(builder)
                toggle.invoke(manager, frame)
            }
            override fun test() {
                lastLit = -1
                showLevel(1f)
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
        const val MAX_BRIGHTNESS = 4095
        /** Nombre de canaux adressables connus par appareil (codes du SDK). */
        val CHANNELS = mapOf("20111" to 15, "22111" to 33, "23111" to 26, "23113" to 26, "24111" to 36, "25111" to 6, "25131" to 4)
    }
}

