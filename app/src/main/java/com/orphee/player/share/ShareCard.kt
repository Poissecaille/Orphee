package com.orphee.player.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.orphee.player.R
import com.orphee.player.data.Track
import com.orphee.player.ui.theme.PixelPalette
import androidx.compose.ui.graphics.toArgb
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Carte de partage façon cassette rétro (1080×1350), en pixel art aux couleurs du thème. */
object ShareCard {
    private const val W = 1080
    private const val H = 1350
    private const val PX = 12 // taille d'un « pixel » du décor

    fun render(context: Context, track: Track, art: Bitmap?, palette: PixelPalette): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = false; isFilterBitmap = false }
        fun fill(color: Int, l: Int, t: Int, r: Int, b: Int) { p.color = color; c.drawRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat(), p) }
        val bg = palette.background.toArgb()
        val surface = palette.surface.toArgb()
        val high = palette.surfaceHigh.toArgb()
        val text = palette.text.toArgb()
        val dim = palette.textDim.toArgb()
        val accent = palette.accent.toArgb()

        c.drawColor(bg)
        // trame de fond discrète
        for (y in 0 until H step PX * 4) for (x in (if ((y / (PX * 4)) % 2 == 0) 0 else PX * 2) until W step PX * 4)
            fill(surface, x, y, x + PX, y + PX)

        // --- cassette ---
        val cl = 60; val ct = 80; val cr = W - 60; val cb = 1040
        fun pixelBox(l: Int, t: Int, r: Int, b: Int, border: Int, inside: Int) {
            fill(inside, l + PX, t + PX, r - PX, b - PX)
            fill(border, l + 2 * PX, t, r - 2 * PX, t + PX); fill(border, l + 2 * PX, b - PX, r - 2 * PX, b)
            fill(border, l, t + 2 * PX, l + PX, b - 2 * PX); fill(border, r - PX, t + 2 * PX, r, b - 2 * PX)
            fill(border, l + PX, t + PX, l + 2 * PX, t + 2 * PX); fill(border, r - 2 * PX, t + PX, r - PX, t + 2 * PX)
            fill(border, l + PX, b - 2 * PX, l + 2 * PX, b - PX); fill(border, r - 2 * PX, b - 2 * PX, r - PX, b - PX)
        }
        pixelBox(cl, ct, cr, cb, text, high)
        // vis aux coins
        listOf(cl + 4 * PX to ct + 4 * PX, cr - 5 * PX to ct + 4 * PX, cl + 4 * PX to cb - 5 * PX, cr - 5 * PX to cb - 5 * PX)
            .forEach { (x, y) -> fill(dim, x, y, x + PX, y + PX) }
        // étiquette (zone pochette)
        val ll = cl + 6 * PX; val lt = ct + 6 * PX; val lr = cr - 6 * PX; val lb = ct + 6 * PX + 600
        pixelBox(ll, lt, lr, lb, accent, surface)
        // pochette pixelisée
        val artSize = 520
        val ax = (W - artSize) / 2; val ay = lt + 40
        if (art != null) {
            val small = Bitmap.createScaledBitmap(art, 32, 32, true)
            c.drawBitmap(small, null, Rect(ax, ay, ax + artSize, ay + artSize), p)
        } else fill(high, ax, ay, ax + artSize, ay + artSize)
        // fenêtre des bobines
        val wl = cl + 16 * PX; val wt = lb + 4 * PX; val wr = cr - 16 * PX; val wb = wt + 15 * PX
        pixelBox(wl, wt, wr, wb, text, bg)
        fun reel(cx: Int, cy: Int) {
            val r = 5
            for (dy in -r..r) for (dx in -r..r) {
                val d = dx * dx + dy * dy
                if (d <= r * r && d >= (r - 2) * (r - 2)) fill(text, cx + dx * PX, cy + dy * PX, cx + dx * PX + PX, cy + dy * PX + PX)
            }
            for (k in -1..1) fill(text, cx + k * PX, cy, cx + k * PX + PX, cy + PX)
        }
        reel(wl + 14 * PX, (wt + wb) / 2); reel(wr - 15 * PX, (wt + wb) / 2)
        fill(accent, wl + 22 * PX, (wt + wb) / 2, wr - 22 * PX, (wt + wb) / 2 + PX) // bande
        // trapèze du bas
        fill(text, cl + 20 * PX, cb - 7 * PX, cr - 20 * PX, cb - 6 * PX)

        // --- textes ---
        val title = ResourcesCompat.getFont(context, R.font.silkscreen) ?: Typeface.MONOSPACE
        val body = ResourcesCompat.getFont(context, R.font.vt323) ?: Typeface.MONOSPACE
        val tp = Paint().apply { isAntiAlias = false; typeface = title; color = text; textSize = 56f; textAlign = Paint.Align.CENTER }
        drawFit(c, track.title.uppercase(), W / 2f, 1130f, tp, W - 120f)
        val bp = Paint().apply { isAntiAlias = false; typeface = body; color = dim; textSize = 64f; textAlign = Paint.Align.CENTER }
        drawFit(c, listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · "), W / 2f, 1200f, bp, W - 120f)
        // mini égaliseur + signature
        val bars = intArrayOf(3, 6, 4, 8, 5, 7, 2, 6, 4)
        bars.forEachIndexed { i, h ->
            for (k in 0 until h) fill(if (k == h - 1) accent else text, 90 + i * 2 * PX, 1300 - k * PX, 90 + i * 2 * PX + PX, 1300 - k * PX + PX - 2)
        }
        val sp = Paint().apply { isAntiAlias = false; typeface = title; color = accent; textSize = 32f; textAlign = Paint.Align.RIGHT }
        c.drawText("ORPHÉE · " + DateFormat.getDateInstance(DateFormat.SHORT).format(Date()), W - 70f, 1300f, sp)
        return bmp
    }

    private fun drawFit(c: Canvas, s: String, x: Float, y: Float, paint: Paint, max: Float) {
        var t = s
        while (t.length > 3 && paint.measureText(t) > max) t = t.dropLast(2).trimEnd() + "…"
        c.drawText(t, x, y, paint)
    }

    fun share(context: Context, bmp: Bitmap, track: Track) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "orphee-partage.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "🎧 ${track.artist} – ${track.title}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Partager").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
