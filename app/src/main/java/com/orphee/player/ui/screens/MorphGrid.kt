package com.orphee.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Liste ⇄ grille pilotée au pincement : la transition suit les doigts (t = 0 liste, 1 grille),
 * les éléments changent de taille et se déplacent vers leur nouvelle place, puis l'animation
 * se termine vers le niveau le plus proche au relâchement.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <T> PinchMorphGrid(
    items: List<T>,
    key: (T) -> Any,
    gridMode: Boolean,
    onModeChange: (Boolean) -> Unit,
    item: @Composable (item: T, t: Float, gridCell: Dp) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val t = remember { Animatable(if (gridMode) 1f else 0f) }
    var gesturing by remember { mutableStateOf(false) }
    // réglage chargé ou modifié ailleurs : on s'y aligne en douceur
    LaunchedEffect(gridMode) { if (!gesturing) t.animateTo(if (gridMode) 1f else 0f, tween(320)) }
    val columns by remember { derivedStateOf { if (t.value > 0.5f) 2 else 1 } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pad = 12.dp
        val gap = 12.dp
        val gridCell = (maxWidth - pad * 2 - gap) / 2
        val pinch = Modifier.pointerInput(Unit) {
            awaitEachGesture {
                var zoom = 1f
                var start = t.value
                var active = false
                do {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    if (ev.changes.count { it.pressed } >= 2) {
                        if (!active) { active = true; gesturing = true; start = t.value; zoom = 1f }
                        zoom *= ev.calculateZoom()
                        // écarter de 40 % = passage complet liste → grille
                        val target = (start + (zoom - 1f) * 2.5f).coerceIn(0f, 1f)
                        scope.launch { t.snapTo(target) }
                    }
                } while (ev.changes.any { it.pressed })
                if (active) {
                    val grid = t.value > 0.5f
                    scope.launch {
                        t.animateTo(if (grid) 1f else 0f, tween(260))
                        gesturing = false
                    }
                    if (grid != gridMode) onModeChange(grid)
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize().then(pinch),
            contentPadding = PaddingValues(horizontal = pad, vertical = lerp(6.dp, pad, t.value)),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(lerp(2.dp, 16.dp, t.value)),
        ) {
            items(items, key = key) { x ->
                androidx.compose.foundation.layout.Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) {
                    item(x, t.value, gridCell)
                }
            }
        }
    }
}

/**
 * Élément qui se métamorphose : en liste, petite pochette à gauche et texte à droite ;
 * en grille, grande pochette et texte dessous. Toutes les positions sont interpolées selon t.
 */
@Composable
fun MorphTile(
    t: Float,
    gridCell: Dp,
    modifier: Modifier = Modifier,
    listCover: Dp = 52.dp,
    cover: @Composable (Modifier) -> Unit,
    text: @Composable () -> Unit,
) {
    Layout(
        modifier = modifier,
        content = {
            cover(Modifier)
            Column { text() }
        },
    ) { measurables, constraints ->
        val gapX = 12.dp.roundToPx()
        val gapY = 6.dp.roundToPx()
        val coverPx = lerp(listCover, gridCell, t).roundToPx().coerceAtMost(constraints.maxWidth)
        val coverP = measurables[0].measure(Constraints.fixed(coverPx, coverPx))
        val listTextW = (constraints.maxWidth - listCover.roundToPx() - gapX).coerceAtLeast(0)
        val textW = (listTextW + (constraints.maxWidth - listTextW) * t).roundToInt().coerceIn(0, constraints.maxWidth)
        val textP = measurables[1].measure(Constraints(maxWidth = textW))
        val listH = maxOf(listCover.roundToPx(), textP.height)
        val gridH = coverPx + gapY + textP.height
        val h = (listH + (gridH - listH) * t).roundToInt()
        layout(constraints.maxWidth, h) {
            val coverY = ((listH - coverPx) / 2f * (1 - t)).roundToInt().coerceAtLeast(0)
            coverP.place(0, coverY)
            val tx = ((listCover.roundToPx() + gapX) * (1 - t)).roundToInt()
            val ty = ((listH - textP.height) / 2f * (1 - t) + (coverPx + gapY) * t).roundToInt()
            textP.place(tx, ty)
        }
    }
}
