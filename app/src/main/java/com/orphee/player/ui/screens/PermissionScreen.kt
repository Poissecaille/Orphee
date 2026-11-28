package com.orphee.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.orphee.player.ui.components.PixelIcon
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType

@Composable
fun PermissionScreen(onRequest: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxSize().background(p.background).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PixelIcon(PixelIcons.Note, size = 72.dp, tint = p.accent)
        Spacer(Modifier.height(24.dp))
        Text("ORPHÉE", style = PixelType.display, color = p.text)
        Spacer(Modifier.height(16.dp))
        Text(
            "Pour lire ta musique, Orphée a besoin d'accéder aux fichiers audio de ton téléphone.",
            style = PixelType.body, color = p.textDim, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        PixelTextButton("Autoriser", onRequest, icon = PixelIcons.Play)
        Spacer(Modifier.size(8.dp))
    }
}
