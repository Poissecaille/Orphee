package com.orphee.player.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

/** Carte de partage : pochette + cassette vintage PixelLab (1080×1350), en pixel art aux couleurs du thème. */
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

        // --- pochette (pixelisée, en haut) ---
        val artSize = 512
        val ax = (W - artSize) / 2; val ay = 50
        if (art != null) {
            val small = Bitmap.createScaledBitmap(art, 32, 32, true)
            c.drawBitmap(small, null, Rect(ax, ay, ax + artSize, ay + artSize), p)
        } else fill(high, ax, ay, ax + artSize, ay + artSize)

        // --- cassette vintage PixelLab (240×152, agrandie ×4) ---
        val scale = 4
        val cx = 60; val cy = 600
        val cassette = BitmapFactory.decodeResource(context.resources, R.drawable.pl_share_cassette,
            BitmapFactory.Options().apply { inScaled = false })
        if (cassette != null) {
            c.drawBitmap(cassette, null, Rect(cx, cy, cx + cassette.width * scale, cy + cassette.height * scale), p)
        }
        // étiquette crème de la cassette : x=32, y=20, w=174, h=29 (pixels de l'image source)
        val labelL = cx + 32 * scale; val labelT = cy + 20 * scale
        val labelW = 174 * scale; val labelH = 29 * scale

        // --- textes ---
        val title = ResourcesCompat.getFont(context, R.font.silkscreen) ?: Typeface.MONOSPACE
        val body = ResourcesCompat.getFont(context, R.font.vt323) ?: Typeface.MONOSPACE
        val tp = Paint().apply { isAntiAlias = false; typeface = title; color = 0xFF1A1A1A.toInt(); textSize = 44f; textAlign = Paint.Align.CENTER }
        val label = track.title.uppercase()
        while (tp.textSize > 26f && tp.measureText(label) > labelW - 32) tp.textSize -= 2f
        val ty = labelT + labelH / 2f - (tp.descent() + tp.ascent()) / 2f
        drawFit(c, label, labelL + labelW / 2f, ty, tp, labelW - 32f)
        // artiste : centré sur la partie crème du bas de la cassette (x=32, y=86, w=174, h=17)
        val lowT = cy + 86 * scale; val lowH = 17 * scale
        val ap = Paint().apply { isAntiAlias = false; typeface = title; color = 0xFF1A1A1A.toInt(); textSize = 40f; textAlign = Paint.Align.CENTER }
        val artist = track.artist.uppercase()
        while (ap.textSize > 24f && ap.measureText(artist) > labelW - 32) ap.textSize -= 2f
        drawFit(c, artist, labelL + labelW / 2f, lowT + lowH / 2f - (ap.descent() + ap.ascent()) / 2f, ap, labelW - 32f)
        // album sous la cassette, puis la date
        val bp = Paint().apply { isAntiAlias = false; typeface = body; color = text; textSize = 64f; textAlign = Paint.Align.CENTER }
        if (track.album.isNotBlank()) drawFit(c, track.album, W / 2f, 1262f, bp, W - 120f)
        val sp = Paint().apply { isAntiAlias = false; typeface = title; color = accent; textSize = 30f; textAlign = Paint.Align.CENTER }
        c.drawText(DateFormat.getDateInstance(DateFormat.SHORT).format(Date()), W / 2f, 1320f, sp)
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
