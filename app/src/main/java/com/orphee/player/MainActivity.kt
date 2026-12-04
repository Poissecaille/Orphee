package com.orphee.player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.OrpheeRoot
import com.orphee.player.ui.theme.OrpheeTheme
import com.orphee.player.ui.theme.Palettes

class MainActivity : ComponentActivity() {

    private var permissionGranted by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        permissionGranted = result[Manifest.permission.READ_MEDIA_AUDIO] == true || hasAudioPermission()
        if (permissionGranted) container.music.reload()
    }

    private val container get() = (application as OrpheeApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        permissionGranted = hasAudioPermission()
        container.music.reload()
        container.player.connect()
        if (!permissionGranted) requestPermissions()
        handleShare(intent)
        // file de téléchargements restaurée (après une mise à jour par ex.) : on la relance
        container.downloader.resumeIfPending()
        // propositions « Découvrir » : remplissage doux en arrière-plan peu après l'ouverture
        container.scope.launch { kotlinx.coroutines.delay(30_000); if (hasAudioPermission()) container.discovery.start() }

        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalContainer provides container) {
                OrpheeTheme(Palettes.byId(settings.paletteId)) {
                    OrpheeRoot(permissionGranted = permissionGranted, onRequestPermission = ::requestPermissions)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** Lien reçu via « Partager » : ouvre le téléchargeur prérempli. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val url = Regex("https?://\\S+").find(text)?.value ?: return
        container.downloader.sharedUrl.value = url
    }

    override fun onStart() {
        super.onStart()
        container.player.connect()
    }

    private fun hasAudioPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun requestPermissions() {
        val perms = if (android.os.Build.VERSION.SDK_INT >= 33)
            arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        permissionLauncher.launch(perms)
    }
}
