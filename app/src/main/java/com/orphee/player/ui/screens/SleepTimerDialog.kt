package com.orphee.player.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.data.formatDuration
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType

/** Choix du minuteur de sommeil (baisse progressive jusqu'à un volume calme, puis fondu et pause). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SleepTimerDialog(onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val st by c.sleepTimer.state.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("MINUTEUR DE SOMMEIL", style = PixelType.title, color = p.text) },
        text = {
            Column {
                if (st.active) {
                    Text("Arrêt dans ${formatDuration(st.remainingMs())}", style = PixelType.body, color = p.accent)
                    Spacer(Modifier.height(8.dp))
                }
                Choices(listOf(15, 30, 45, 60, 90), -1, { "$it min" }) { m -> c.sleepTimer.start(m); onDismiss() }
                Spacer(Modifier.height(8.dp))
                PixelTextButton("Fin du titre", { c.sleepTimer.startEndOfTrack(); onDismiss() })
                Spacer(Modifier.height(8.dp))
                Text("Le volume baisse très doucement jusqu'à un niveau calme (35 %) et y reste, puis s'éteint en fondu à la fin. Sur le Glyph, la matrice se vide par le haut.",
                    style = PixelType.bodySmall, color = p.textDim)
            }
        },
        confirmButton = { if (st.active) PixelTextButton("Annuler le minuteur", { c.sleepTimer.cancel(); onDismiss() }) },
        dismissButton = { PixelTextButton("Fermer", onDismiss) },
    )
}
