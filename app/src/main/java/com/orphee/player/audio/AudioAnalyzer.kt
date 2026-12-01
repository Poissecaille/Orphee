package com.orphee.player.audio

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Instantané du spectre : [bands] valeurs 0..1 du grave à l'aigu, [energy] niveau global, [bass] énergie des graves. */
class SpectrumFrame(
    val bands: FloatArray, val energy: Float, val bass: Float, val dueNanos: Long,
    /** Forme d'onde récente (32 points, -1..1), pour l'oscilloscope. */
    val wave: FloatArray = FloatArray(32),
)

/**
 * Reçoit le PCM décodé (via TeeAudioProcessor d'ExoPlayer), calcule une FFT et publie un spectre en bandes
 * logarithmiques. Aucune permission micro n'est nécessaire.
 */
@UnstableApi
class AudioAnalyzer : TeeAudioProcessor.AudioBufferSink {

    @Volatile var latencyNanos: Long = 150_000_000L

    private var sampleRate = 44100
    private var channels = 2
    private var encoding = C.ENCODING_PCM_16BIT

    private val ring = FloatArray(FFT_SIZE)
    private var ringPos = 0
    private var sinceLast = 0

    private val re = FloatArray(FFT_SIZE)
    private val im = FloatArray(FFT_SIZE)
    private val window = FloatArray(FFT_SIZE) { (0.5 - 0.5 * cos(2.0 * PI * it / (FFT_SIZE - 1))).toFloat() }

    private val pending = ArrayDeque<SpectrumFrame>()
    private val lock = Any()

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        sampleRate = sampleRateHz
        channels = max(1, channelCount)
        this.encoding = encoding
        ringPos = 0
        sinceLast = 0
        ring.fill(0f)
        synchronized(lock) { pending.clear() }
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        val buf = buffer.duplicate().order(ByteOrder.nativeOrder())
        when (encoding) {
            C.ENCODING_PCM_16BIT -> {
                val frameBytes = 2 * channels
                while (buf.remaining() >= frameBytes) {
                    var sum = 0f
                    for (c in 0 until channels) sum += buf.short / 32768f
                    push(sum / channels)
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                val frameBytes = 4 * channels
                while (buf.remaining() >= frameBytes) {
                    var sum = 0f
                    for (c in 0 until channels) sum += buf.float
                    push(sum / channels)
                }
            }
            else -> Unit
        }
    }

    private fun push(sample: Float) {
        ring[ringPos] = sample
        ringPos = (ringPos + 1) % FFT_SIZE
        if (++sinceLast >= HOP) {
            sinceLast = 0
            analyze()
        }
    }

    private fun analyze() {
        for (i in 0 until FFT_SIZE) {
            val s = ring[(ringPos + i) % FFT_SIZE]
            re[i] = s * window[i]
            im[i] = 0f
        }
        fft(re, im)

        val binHz = sampleRate.toFloat() / FFT_SIZE
        val half = FFT_SIZE / 2
        val bands = FloatArray(BANDS)
        val ratio = (MAX_HZ / MIN_HZ).toDouble()
        var bassSum = 0f
        var bassCount = 0
        var energySum = 0f
        for (b in 0 until BANDS) {
            val lo = MIN_HZ * ratio.pow(b.toDouble() / BANDS).toFloat()
            val hi = MIN_HZ * ratio.pow((b + 1).toDouble() / BANDS).toFloat()
            var i0 = (lo / binHz).toInt()
            var i1 = (hi / binHz).toInt()
            i0 = i0.coerceIn(1, half - 1)
            i1 = i1.coerceIn(i0, half - 1)
            var peak = 0f
            for (i in i0..i1) {
                val m = sqrt(re[i] * re[i] + im[i] * im[i])
                if (m > peak) peak = m
            }
            // amplitude normalisée (fenêtre de Hann : gain cohérent 0.5)
            val amp = peak / (FFT_SIZE / 4f)
            // légère pente pour que les aigus restent visibles (+3 dB/octave)
            val centerHz = sqrt(lo * hi)
            val tilt = 10f * log10(max(centerHz, 1f) / 1000f) * 0.3f * 3.32f
            val db = 20f * log10(max(amp, 1e-6f)) + tilt
            val v = ((db - FLOOR_DB) / -FLOOR_DB).coerceIn(0f, 1f)
            bands[b] = v
            energySum += v
            if (centerHz < 160f) { bassSum += v; bassCount++ }
        }
        // forme d'onde : 32 points pris dans les ~23 dernières ms (amplifiés)
        val wave = FloatArray(WAVE) { k ->
            val idx = (ringPos - 1024 + k * 32 + FFT_SIZE) % FFT_SIZE
            (ring[idx] * 2.5f).coerceIn(-1f, 1f)
        }
        val frame = SpectrumFrame(
            wave = wave,
            bands = bands,
            energy = energySum / BANDS,
            bass = if (bassCount > 0) bassSum / bassCount else 0f,
            dueNanos = System.nanoTime() + latencyNanos,
        )
        synchronized(lock) {
            pending.addLast(frame)
            while (pending.size > 64) pending.removeFirst()
        }
    }

    /** Renvoie la trame la plus récente dont l'instant de diffusion est atteint (compensation de latence). */
    fun latest(now: Long = System.nanoTime()): SpectrumFrame? = synchronized(lock) {
        var result: SpectrumFrame? = null
        while (pending.isNotEmpty() && pending.first().dueNanos <= now) {
            result = pending.removeFirst()
        }
        if (result != null) lastServed = result
        lastServed?.takeIf { now - it.dueNanos < 400_000_000L }
    }

    private var lastServed: SpectrumFrame? = null

    companion object {
        const val FFT_SIZE = 2048
        const val HOP = 1024
        const val BANDS = 48
        const val WAVE = 32
        const val MIN_HZ = 45f
        const val MAX_HZ = 16000f
        const val FLOOR_DB = -62f

        /** FFT radix-2 itérative en place. */
        fun fft(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j xor bit
                if (i < j) {
                    var t = re[i]; re[i] = re[j]; re[j] = t
                    t = im[i]; im[i] = im[j]; im[j] = t
                }
            }
            var len = 2
            while (len <= n) {
                val ang = -2.0 * PI / len
                val wRe = cos(ang).toFloat()
                val wIm = sin(ang).toFloat()
                var i = 0
                while (i < n) {
                    var cRe = 1f
                    var cIm = 0f
                    for (k in 0 until len / 2) {
                        val a = i + k
                        val b = a + len / 2
                        val xRe = re[b] * cRe - im[b] * cIm
                        val xIm = re[b] * cIm + im[b] * cRe
                        re[b] = re[a] - xRe; im[b] = im[a] - xIm
                        re[a] += xRe; im[a] += xIm
                        val nRe = cRe * wRe - cIm * wIm
                        cIm = cRe * wIm + cIm * wRe
                        cRe = nRe
                    }
                    i += len
                }
                len = len shl 1
            }
        }

        /** Rééchantillonne les bandes vers [count] barres (moyenne des bandes couvertes). */
        fun resample(bands: FloatArray, count: Int, out: FloatArray) {
            val n = bands.size
            for (i in 0 until count) {
                val a = i.toFloat() * n / count
                val b = (i + 1).toFloat() * n / count
                val i0 = a.toInt()
                val i1 = min(n - 1, max(i0, b.toInt() - if (b % 1f == 0f) 1 else 0))
                var s = 0f
                var maxV = 0f
                for (k in i0..i1) { s += bands[k]; maxV = max(maxV, bands[k]) }
                out[i] = 0.5f * (s / (i1 - i0 + 1)) + 0.5f * maxV
            }
        }
    }
}
