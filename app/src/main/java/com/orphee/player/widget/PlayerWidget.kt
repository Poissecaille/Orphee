package com.orphee.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.orphee.player.MainActivity
import com.orphee.player.R
import com.orphee.player.playback.PlaybackService
import com.orphee.player.ui.theme.PixelPalette
import com.orphee.player.ui.theme.Palettes
import kotlin.random.Random

/** Dernier état affiché (le widget est mis à jour par le service de lecture). */
data class WidgetState(
    val title: String = "Orphée",
    val artist: String = "Touchez pour ouvrir",
    val isPlaying: Boolean = false,
    val art: Bitmap? = null,
    val paletteId: String = "nothing",
)

/** Widget d'écran d'accueil pixel : pochette, titre, mini-égaliseur et commandes. */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        push(context, last)
    }

    companion object {
        @Volatile var last = WidgetState()

        fun push(context: Context, state: WidgetState) {
            last = state
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
            if (ids.isEmpty()) return
            manager.updateAppWidget(ids, build(context, state))
        }

        private fun build(context: Context, s: WidgetState): RemoteViews {
            val pal = Palettes.byId(s.paletteId)
            val v = RemoteViews(context.packageName, R.layout.widget_player)
            v.setImageViewBitmap(R.id.widget_art, artBitmap(s.art, pal))
            v.setImageViewBitmap(R.id.widget_text, textBitmap(context, s, pal))
            v.setImageViewBitmap(R.id.widget_eq, eqBitmap(s.isPlaying, pal))
            v.setImageViewResource(R.id.widget_play, if (s.isPlaying) R.drawable.widget_pause else R.drawable.widget_play)
            v.setInt(R.id.widget_play, "setColorFilter", pal.accent.toArgb())
            v.setInt(R.id.widget_prev, "setColorFilter", pal.text.toArgb())
            v.setInt(R.id.widget_next, "setColorFilter", pal.text.toArgb())
            v.setOnClickPendingIntent(R.id.widget_prev, media(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
            v.setOnClickPendingIntent(R.id.widget_play, media(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            v.setOnClickPendingIntent(R.id.widget_next, media(context, KeyEvent.KEYCODE_MEDIA_NEXT))
            val open = PendingIntent.getActivity(context, 10, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.widget_art, open)
            v.setOnClickPendingIntent(R.id.widget_text, open)
            return v
        }

        /** Commande transmise au service de lecture comme un bouton multimédia. */
        private fun media(context: Context, keyCode: Int): PendingIntent {
            val intent = Intent(context, PlaybackService::class.java)
                .setAction(Intent.ACTION_MEDIA_BUTTON)
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            return PendingIntent.getForegroundService(context, keyCode, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        /** Pochette réduite à 32 px puis agrandie sans lissage (pixels nets). */
        private fun artBitmap(art: Bitmap?, pal: PixelPalette): Bitmap {
            val out = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val p = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
            if (art != null) {
                val small = Bitmap.createScaledBitmap(art, 32, 32, true)
                c.drawBitmap(Bitmap.createScaledBitmap(small, 192, 192, false), 0f, 0f, p)
            } else {
                c.drawColor(pal.surface.toArgb())
                p.color = pal.accent.toArgb()
                // petite cassette de remplacement
                val cell = 12f
                listOf(3 to 5, 4 to 5, 5 to 5, 6 to 5, 7 to 5, 8 to 5, 9 to 5, 10 to 5, 11 to 5, 12 to 5).forEach { (x, y) ->
                    c.drawRect(x * cell, y * cell, x * cell + cell, y * cell + cell, p)
                    c.drawRect(x * cell, (y + 5) * cell, x * cell + cell, (y + 5) * cell + cell, p)
                }
                for (y in 5..10) { c.drawRect(3 * cell, y * cell, 4 * cell, y * cell + cell, p); c.drawRect(12 * cell, y * cell, 13 * cell, y * cell + cell, p) }
                c.drawRect(6 * cell, 7 * cell, 7 * cell, 8 * cell, p); c.drawRect(9 * cell, 7 * cell, 10 * cell, 8 * cell, p)
            }
            return out
        }

        private fun textBitmap(context: Context, s: WidgetState, pal: PixelPalette): Bitmap {
            val out = Bitmap.createBitmap(700, 110, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val title = ResourcesCompat.getFont(context, R.font.silkscreen) ?: Typeface.MONOSPACE
            val body = ResourcesCompat.getFont(context, R.font.vt323) ?: Typeface.MONOSPACE
            val tp = Paint().apply { typeface = title; textSize = 40f; color = pal.text.toArgb(); isAntiAlias = false }
            val bp = Paint().apply { typeface = body; textSize = 44f; color = pal.textDim.toArgb(); isAntiAlias = false }
            c.drawText(ellipsize(s.title.uppercase(), tp, 690f), 0f, 44f, tp)
            c.drawText(ellipsize(s.artist, bp, 690f), 0f, 98f, bp)
            return out
        }

        private fun eqBitmap(playing: Boolean, pal: PixelPalette): Bitmap {
            val out = Bitmap.createBitmap(72, 40, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val p = Paint()
            for (i in 0 until 6) {
                val h = if (playing) 2 + Random.nextInt(7) else 1
                for (k in 0 until h) {
                    p.color = if (k == h - 1 && playing) pal.accent.toArgb() else pal.bars[(k * pal.bars.size / 9).coerceIn(0, pal.bars.size - 1)].toArgb()
                    c.drawRect(i * 12f, 40f - (k + 1) * 4.5f, i * 12f + 9f, 40f - k * 4.5f - 1f, p)
                }
            }
            return out
        }

        private fun ellipsize(t: String, p: Paint, max: Float): String {
            var s = t
            while (s.length > 2 && p.measureText(s) > max) s = s.dropLast(2) + "…"
            return s
        }
    }
}
