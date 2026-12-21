package com.orphee.player.ui.screens

import android.graphics.Bitmap
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.orphee.player.data.Track
import com.orphee.player.share.ShareCard
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Aperçu de la carte de partage puis envoi (WhatsApp, etc.). */
@Composable
fun ShareCardDialog(track: Track, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    var card by remember(track.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(track.id, p.id) {
        card = withContext(Dispatchers.Default) {
            val art = com.orphee.player.OrpheeAppHolder.container(ctx).artLoader.full(track)
            ShareCard.render(ctx, track, art, p)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("PARTAGER", style = PixelType.title, color = p.text) },
        text = {
            Box(Modifier.fillMaxWidth().aspectRatio(1080f / 1350f), contentAlignment = Alignment.Center) {
                val b = card
                if (b == null) Text("Création de la carte…", style = PixelType.body, color = p.textDim)
                else Image(b.asImageBitmap(), null, Modifier.fillMaxWidth(), filterQuality = FilterQuality.None)
            }
        },
        // boutons centrés sous la carte (AlertDialog les colle à droite par défaut)
        confirmButton = {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            ) {
                PixelTextButton("Fermer", onDismiss)
                PixelTextButton("Partager", { card?.let { ShareCard.share(ctx, it, track); onDismiss() } }, icon = PixelIcons.Share)
            }
        },
    )
}
