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

    // Infos fournies par le service de lecture (titre, style, pochette, progression)
    @Volatile var nowTitle: String = "ORPHEE"
    @Volatile var nowGenre: String = ""
    @Volatile var nowArt: FloatArray? = null
    @Volatile var progress: Float = 0f
    /** État du minuteur de sommeil (fourni par le conteneur). */
    var sleepProvider: () -> com.orphee.player.playback.SleepState = { com.orphee.player.playback.SleepState() }
    @Volatile private var flashUntil = 0L

    /** Morceau en cours : texte défilant, style (motif par style), pochette en niveaux de gris. */
    fun setNowPlaying(title: String, artist: String, genre: String, art: android.graphics.Bitmap?) {
        nowTitle = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" · ")
        nowGenre = genre
        nowArt = art?.let { bmp ->
            val small = android.graphics.Bitmap.createScaledBitmap(bmp, 32, 32, true)
            FloatArray(32 * 32) { i ->
                val c = small.getPixel(i % 32, i / 32)
                (0.3f * ((c shr 16) and 0xff) + 0.59f * ((c shr 8) and 0xff) + 0.11f * (c and 0xff)) / 255f
            }
        }
    }

    /** Animation « téléchargement terminé » (flèche puis coche) par-dessus le motif. */
    fun flashDownload() { flashUntil = System.currentTimeMillis() + 2_600 }

    /** Motif suivant (appui long sur l'écran de lecture) ; renvoie son nom. */
    fun nextPattern(): String {
        val ids = GlyphPattern.ids
        val cur = settings.settings.value.glyphPattern
        val next = ids[(ids.indexOf(cur) + 1).mod(ids.size)]
        scope.launch { settings.setGlyphPattern(next) }
        return GlyphPattern.label(next)
    }

    /** Motif associé à un style (personnalisé, sinon association par défaut). */
    fun patternForGenre(genre: String, customMap: String): String? {
        val custom = customMap.split(';').mapNotNull { e -> e.split('=').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        custom[genre]?.let { return it.takeIf { id -> id in GlyphPattern.ids } }
        return defaultForGenre(genre)
    }
    private var loop: Job? = null
    private var backend: Backend? = null

    init {
        scope.launch {
            combine(settings.settings.map { it.glyphEnabled to it.glyphAmbient }.distinctUntilChanged(), playing) { (en, amb), pl -> en && (pl || amb) }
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
        val cache = HashMap<String, GlyphPattern>()
        val n = b.matrixSize
        val frame = FloatArray(max(1, n * n))
        var last = System.nanoTime()
        var errors = 0
        var rotateIndex = 0
        var rotateTitle = nowTitle
        var rotateAt = System.currentTimeMillis()
        while (isActive && b.alive) {
            val cfg = settings.settings.value
            val now = System.nanoTime()
            val dt = ((now - last) / 1e9f).coerceIn(0.005f, 0.2f)
            last = now
            val isPlaying = playing.value
            val inp = signal.update(if (isPlaying) analyzer.latest() else null, dt, cfg.glyphSensitivity / 100f, demo = false)
            inp.text = nowTitle; inp.art = nowArt; inp.progress = progress; inp.playing = isPlaying

            // rotation automatique
            if (cfg.glyphRotate == -1 && nowTitle != rotateTitle) { rotateTitle = nowTitle; rotateIndex++ }
            if (cfg.glyphRotate > 0 && System.currentTimeMillis() - rotateAt > cfg.glyphRotate * 60_000L) {
                rotateAt = System.currentTimeMillis(); rotateIndex++
            }
            val id = effectivePattern(cfg, isPlaying, rotateIndex)
            val pattern = cache.getOrPut(id) { GlyphPattern.create(id) }
            val bright = cfg.glyphBrightness / 100f
            val ok = runCatching {
                if (n > 0) {
                    pattern.render(inp, frame, n)
                    applyOverlays(frame, n, cfg, inp)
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

    /** Priorité : mode lampe (pause) > motif du style > rotation > motif choisi. */
    private fun effectivePattern(cfg: com.orphee.player.data.AppSettings, isPlaying: Boolean, rotateIndex: Int): String {
        if (!isPlaying && cfg.glyphAmbient) return "ambient"
        if (cfg.glyphByGenre) patternForGenre(nowGenre, cfg.glyphGenreMap)?.let { return it }
        if (cfg.glyphRotate != 0) {
            val ids = GlyphPattern.ids.filter { it != "ambient" }
            val base = ids.indexOf(cfg.glyphPattern).coerceAtLeast(0)
            return ids[(base + rotateIndex).mod(ids.size)]
        }
        return cfg.glyphPattern
    }

    /** Anneau de progression, sablier du minuteur, animation de téléchargement. */
    private fun applyOverlays(f: FloatArray, n: Int, cfg: com.orphee.player.data.AppSettings, inp: GlyphInput) {
        // minuteur de sommeil : la matrice se vide par le haut au fil du temps restant
        val sleep = sleepProvider()
        if (sleep.active) {
            val cleared = (sleep.elapsedFraction() * n).toInt()
            for (y in 0 until cleared.coerceAtMost(n)) for (x in 0 until n) f[y * n + x] = 0f
        }
        // anneau de progression (pourtour, dans le sens horaire depuis le haut)
        if (cfg.glyphRing && inp.playing) {
            val perimeter = ArrayList<Int>(4 * n)
            val mid = n / 2
            for (x in mid until n) perimeter += x
            for (y in 1 until n) perimeter += y * n + (n - 1)
            for (x in n - 2 downTo 0) perimeter += (n - 1) * n + x
            for (y in n - 2 downTo 1) perimeter += y * n
            for (x in 1 until mid) perimeter += x
            val lit = (inp.progress.coerceIn(0f, 1f) * perimeter.size).toInt()
            perimeter.forEachIndexed { i, idx -> f[idx] = if (i < lit) 0.55f else 0f }
        }
        // téléchargement terminé : flèche qui descend, puis coche
        val left = flashUntil - System.currentTimeMillis()
        if (left > 0) {
            f.fill(0f)
            val c = n / 2
            if (left > 1_200) {
                val dy = ((2_600 - left) / 120 % 4).toInt()
                for (y in -3..1) f.setSafe(n, c, c - 2 + y + dy - 1, 1f)
                for (k in 1..2) { f.setSafe(n, c - k, c + dy - k, 1f); f.setSafe(n, c + k, c + dy - k, 1f) }
                for (x in -3..3) f.setSafe(n, c + x, n - 2, 0.6f)
            } else {
                listOf(-3 to 0, -2 to 1, -1 to 2, 0 to 1, 1 to 0, 2 to -1, 3 to -2).forEach { (dx, dy) -> f.setSafe(n, c + dx, c + dy, 1f) }
            }
        }
    }

    private fun FloatArray.setSafe(n: Int, x: Int, y: Int, v: Float) { if (x in 0 until n && y in 0 until n) this[y * n + x] = v }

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

    companion object {
        /** Association par défaut d'un style à un motif (mots-clés). */
        fun defaultForGenre(genre: String): String? {
            val g = genre.lowercase()
            return when {
                listOf("metal", "core", "punk", "hard rock", "grunge").any { it in g } -> "fire"
                listOf("rap", "hip", "trap", "drill", "r&b").any { it in g } -> "dancer"
                listOf("electro", "électro", "house", "techno", "trance", "edm", "dubstep", "drum").any { it in g } -> "radial"
                listOf("lo-fi", "lofi", "ambient", "jazz", "classique", "classical", "chill").any { it in g } -> "wave"
                listOf("synthwave", "chiptune", "8bit").any { it in g } -> "invaders"
                listOf("pop", "k-pop", "disco", "funk").any { it in g } -> "heart"
                listOf("rock", "indie", "alternative").any { it in g } -> "bars"
                listOf("bande originale", "soundtrack", "anime").any { it in g } -> "notes"
                else -> null
            }
        }
        private const val TAG = "OrpheeGlyph"
        const val KETCHUM = "com.nothing.ketchum."
        const val MAX_BRIGHTNESS = 4095
        /** Nombre de canaux adressables connus par appareil (codes du SDK). */
        val CHANNELS = mapOf("20111" to 15, "22111" to 33, "23111" to 26, "23113" to 26, "24111" to 36, "25111" to 6, "25131" to 4)
    }
}

