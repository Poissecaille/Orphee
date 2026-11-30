package com.orphee.player.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.data.formatDuration
import com.orphee.player.download.DownloadJob
import com.orphee.player.download.JobStatus
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelIcon
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.delay
import kotlin.math.floor

/** Étapes affichées dans la frise, dans l'ordre. */
private val steps = listOf(
    JobStatus.ANALYZING to "Analyse",
    JobStatus.DOWNLOADING to "Téléch.",
    JobStatus.CONVERTING to "MP3+vol.",
    JobStatus.EMBEDDING to "Pochette",
    JobStatus.SAVING to "Rangement",
)

private fun stepIndex(s: JobStatus) = when (s) {
    JobStatus.QUEUED -> -1
    JobStatus.DONE -> steps.size
    else -> steps.indexOfFirst { it.first == s }
}

/** Frise d'étapes pixel : faites = cochées, en cours = clignotante, à venir = creuses. */
@Composable
fun StageStepper(job: DownloadJob) {
    val p = LocalPalette.current
    val failedAt = if (job.status == JobStatus.ERROR) job.failedStage?.let(::stepIndex)?.takeIf { it >= 0 } ?: 0 else null
    val current = failedAt ?: stepIndex(job.status)
    val blink by rememberInfiniteTransition(label = "blink").animateFloat(
        initialValue = 1f, targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(450, easing = LinearEasing), RepeatMode.Reverse), label = "a",
    )
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        steps.forEachIndexed { i, (_, label) ->
            val done = i < current
            val active = i == current && !job.finished
            val error = failedAt != null && i == failedAt
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Canvas(Modifier.size(14.dp).alpha(if (active) blink else 1f)) {
                    val t = floor(2.dp.toPx())
                    val color = when {
                        error -> p.accent
                        done || active -> p.primary
                        else -> p.surfaceHigh
                    }
                    if (error) {
                        // croix d'erreur
                        val n = 5
                        val c = size.width / n
                        for (k in 0 until n) {
                            drawRect(color, Offset(k * c, k * c), Size(c, c))
                            drawRect(color, Offset((n - 1 - k) * c, k * c), Size(c, c))
                        }
                    } else if (done || active) drawRect(color)
                    else {
                        drawRect(color, Offset.Zero, Size(size.width, t))
                        drawRect(color, Offset(0f, size.height - t), Size(size.width, t))
                        drawRect(color, Offset.Zero, Size(t, size.height))
                        drawRect(color, Offset(size.width - t, 0f), Size(t, size.height))
                    }
                }
                Text(label, style = PixelType.small, color = if (done || active) p.text else p.textDim,
                    textAlign = TextAlign.Center, maxLines = 1)
            }
        }
    }
}

/** Barre de progression : réelle pour le téléchargement, blocs qui défilent sinon. */
@Composable
fun StageBar(job: DownloadJob) {
    val p = LocalPalette.current
    if (job.status == JobStatus.DOWNLOADING && job.progress > 0f) {
        Canvas(Modifier.fillMaxWidth().height(8.dp).padding(top = 2.dp)) {
            val cell = floor(4.dp.toPx())
            val n = (size.width / cell).toInt()
            val lit = (job.progress * n).toInt()
            for (i in 0 until n) drawRect(if (i < lit) p.accent else p.surfaceHigh, Offset(i * cell, 0f), Size(cell - 1f, size.height))
        }
    } else {
        val shift by rememberInfiniteTransition(label = "march").animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)), label = "m",
        )
        Canvas(Modifier.fillMaxWidth().height(8.dp).padding(top = 2.dp)) {
            val cell = floor(4.dp.toPx())
            val n = (size.width / cell).toInt()
            val offset = (shift * 8).toInt()
            for (i in 0 until n) {
                val on = (i + offset) % 8 < 3
                drawRect(if (on) p.accent else p.surfaceHigh, Offset((n - 1 - i) * cell, 0f), Size(cell - 1f, size.height))
            }
        }
    }
}

/** Temps écoulé sur l'étape en cours, rafraîchi chaque seconde. */
@Composable
fun rememberElapsed(since: Long, running: Boolean): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since, running) {
        while (running) { now = System.currentTimeMillis(); delay(1000) }
    }
    return formatDuration((now - since).coerceAtLeast(0))
}

/** Bandeau compact affiché au-dessus du mini-lecteur pendant les téléchargements. */
@Composable
fun DownloadStrip(onOpen: () -> Unit) {
    val p = LocalPalette.current
    val jobs by LocalContainer.current.downloader.jobs.collectAsStateWithLifecycle()
    val active = jobs.filter { !it.finished }
    val current = active.firstOrNull { it.status != JobStatus.QUEUED } ?: return
    val elapsed = rememberElapsed(current.stageStartedAt, true)
    Column(Modifier.fillMaxWidth().background(p.surfaceHigh).clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(PixelIcons.Download, size = 12.dp, tint = p.accent)
            Spacer(Modifier.width(8.dp))
            OneLine(current.meta?.title ?: current.displayTitle, PixelType.bodySmall, p.text, Modifier.weight(1f))
            val pct = if (current.status == JobStatus.DOWNLOADING) " ${(current.progress * 100).toInt()}%" else ""
            Text("${current.status.label}$pct · $elapsed" + if (active.size > 1) " · +${active.size - 1}" else "",
                style = PixelType.small, color = p.textDim, maxLines = 1)
        }
        Box(Modifier.fillMaxWidth()) { StageBar(current) }
    }
}

/** Pastille numérotée (téléchargements actifs) à superposer à une icône. */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val p = LocalPalette.current
    Box(modifier.background(p.accent).padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
        Text(if (count > 9) "9+" else "$count", style = PixelType.small, color = p.onAccent)
    }
}
