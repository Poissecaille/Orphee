package com.orphee.player.ui

import android.net.Uri
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.orphee.player.ui.screens.CollectionKind
import com.orphee.player.ui.screens.CollectionScreen
import com.orphee.player.ui.screens.DownloadScreen
import com.orphee.player.ui.screens.DownloadStrip
import com.orphee.player.ui.screens.DriveScreen
import com.orphee.player.ui.screens.EqualizerScreen
import com.orphee.player.ui.screens.GlyphScreen
import com.orphee.player.ui.screens.HomeScreen
import com.orphee.player.ui.screens.LibraryScreen
import com.orphee.player.ui.screens.MiniPlayer
import com.orphee.player.ui.screens.NowPlayingScreen
import com.orphee.player.ui.screens.PermissionScreen
import com.orphee.player.ui.screens.QueueScreen
import com.orphee.player.ui.screens.SearchScreen
import com.orphee.player.ui.screens.SettingsScreen
import com.orphee.player.ui.theme.LocalPalette

object Routes {
    const val LIBRARY = "library"
    const val COLLECTION = "collection/{kind}/{key}"
    const val PLAYER = "player"
    const val QUEUE = "queue"
    const val SETTINGS = "settings"
    const val EQUALIZER = "equalizer"
    const val SEARCH = "search"
    const val DOWNLOAD = "download"
    const val GLYPH = "glyph"
    const val HOME = "home"
    const val DRIVE = "drive"
    fun collection(kind: CollectionKind, key: String) = "collection/${kind.name}/${Uri.encode(key)}"
}

/** Navigation partagée par tous les écrans. */
class Nav(private val controller: NavHostController) {
    /**
     * Retour à l'écran précédent. Jamais au-delà de l'écran d'accueil : vider la pile laissait
     * l'appli sur un écran vide (mini-lecteur seul), par ex. après un double appui sur « retour »
     * pendant l'animation de fermeture.
     */
    fun back() { if (controller.previousBackStackEntry != null) controller.popBackStack() }
    fun open(route: String) { controller.navigate(route) { launchSingleTop = true } }
    fun collection(kind: CollectionKind, key: String) = open(Routes.collection(kind, key))

    /** Revient à [route] s'il est déjà dans la pile (l'écran courant coulisse), sinon l'ouvre. */
    fun openOrReturn(route: String) {
        val inStack = runCatching { controller.getBackStackEntry(route) }.isSuccess
        if (inStack) controller.popBackStack(route, inclusive = false) else open(route)
    }
}

@Composable
fun OrpheeRoot(permissionGranted: Boolean, onRequestPermission: () -> Unit) {
    val palette = LocalPalette.current
    if (!permissionGranted) {
        PermissionScreen(onRequestPermission)
        return
    }
    val controller = rememberNavController()
    val nav = Nav(controller)
    val entry by controller.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val shared by LocalContainer.current.downloader.sharedUrl.collectAsStateWithLifecycle()
    LaunchedEffect(shared) { if (shared != null && route != Routes.DOWNLOAD) nav.open(Routes.DOWNLOAD) }

    Box(Modifier.fillMaxSize().background(palette.background)) {
        Column(Modifier.fillMaxSize()) {
            NavHost(
                navController = controller,
                startDestination = Routes.LIBRARY,
                modifier = Modifier.weight(1f),
                enterTransition = { fadeIn() },
                exitTransition = { fadeOut() },
            ) {
                composable(Routes.LIBRARY) { LibraryScreen(nav) }
                composable(Routes.COLLECTION) { e ->
                    val kind = CollectionKind.valueOf(e.arguments?.getString("kind") ?: CollectionKind.ALBUM.name)
                    val key = Uri.decode(e.arguments?.getString("key").orEmpty())
                    CollectionScreen(nav, kind, key)
                }
                composable(
                    Routes.PLAYER,
                    enterTransition = { slideInVertically { it } },
                    exitTransition = { slideOutVertically { it } },
                ) { NowPlayingScreen(nav) }
                composable(Routes.QUEUE) { QueueScreen(nav) }
                composable(Routes.SETTINGS) { SettingsScreen(nav) }
                composable(Routes.EQUALIZER) { EqualizerScreen(nav) }
                composable(Routes.SEARCH) { SearchScreen(nav) }
                composable(Routes.DOWNLOAD) { DownloadScreen(nav) }
                composable(Routes.GLYPH) { GlyphScreen(nav) }
                composable(Routes.HOME) { HomeScreen(nav) }
                composable(Routes.DRIVE) { DriveScreen(nav) }
            }
            if (route != Routes.PLAYER && route != Routes.DOWNLOAD) {
                DownloadStrip(onOpen = { nav.open(Routes.DOWNLOAD) })
            }
            if (route != Routes.PLAYER) {
                val container = LocalContainer.current
                val state by container.player.state.collectAsStateWithLifecycle()
                if (state.currentId != null) {
                    MiniPlayer(onOpen = { nav.open(Routes.PLAYER) }, modifier = Modifier.navigationBarsPadding())
                } else {
                    Box(Modifier.navigationBarsPadding().align(Alignment.CenterHorizontally))
                }
            }
        }
    }
}
