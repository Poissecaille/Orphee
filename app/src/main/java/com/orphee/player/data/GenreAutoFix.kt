package com.orphee.player.data

import com.orphee.player.download.GenreResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.Normalizer

/** Avancement de la détection automatique des styles manquants. */
data class AutoFixState(val running: Boolean = false, val done: Int = 0, val total: Int = 0, val found: Int = 0, val finished: Boolean = false)

/**
 * Détecte en arrière-plan (iTunes puis Deezer, 1 titre toutes les ~1,5 s) le style des titres
 * « Sans genre ». Continue même si on quitte l'écran.
 */
class GenreAutoFix(private val overrides: GenreOverrides, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(AutoFixState())
    val state: StateFlow<AutoFixState> = _state.asStateFlow()
    private var job: Job? = null

    fun run(tracks: List<Track>) {
        if (job?.isActive == true || tracks.isEmpty()) return
        _state.value = AutoFixState(running = true, total = tracks.size)
        job = scope.launch(Dispatchers.IO) {
            var found = 0
            tracks.forEachIndexed { i, t ->
                val g = runCatching { GenreResolver.online(t.artist, t.title) }.getOrNull()
                if (g != null) { overrides.set(listOf(t.id), GenreNames.pretty(g)); found++ }
                _state.value = AutoFixState(running = true, done = i + 1, total = tracks.size, found = found)
                delay(1_500)
            }
            _state.value = AutoFixState(done = tracks.size, total = tracks.size, found = found, finished = true)
        }
    }

    fun cancel() {
        job?.cancel()
        _state.value = _state.value.copy(running = false, finished = true)
    }
}

/** Mise en forme des noms de styles : « nordic » → « Nordic », « hard rock » et « Hard Rock » regroupés. */
object GenreNames {
    fun key(g: String): String = Normalizer.normalize(g.trim().lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[\\s_\\-/]+"), " ").trim()

    /** Majuscule en tête de chaque mot (seulement pour un nom écrit tout en minuscules). */
    fun pretty(g: String): String {
        val t = g.trim().replace(Regex("\\s+"), " ")
        if (t != t.lowercase()) return t
        return t.split(" ").joinToString(" ") { w ->
            w.split("-").joinToString("-") { part -> part.replaceFirstChar { it.titlecase() } }
        }
    }

    /** Remplace chaque style par la forme la plus courante de son groupe (en évitant le tout-minuscules). */
    fun canonicalize(tracks: List<Track>): List<Track> {
        val groups = tracks.groupBy { key(it.genre) }
        val names = groups.mapValues { (_, list) ->
            val variants = list.groupingBy { it.genre.trim().replace(Regex("\\s+"), " ") }.eachCount()
            val best = variants.entries.filter { it.key != it.key.lowercase() }.maxByOrNull { it.value }?.key
                ?: variants.maxBy { it.value }.key
            pretty(best)
        }
        return tracks.map { t -> names[key(t.genre)]?.takeIf { it != t.genre }?.let { t.copy(genre = it) } ?: t }
    }
}
