package com.orphee.player

/** Version lue depuis le PackageManager (évite d'activer BuildConfig). */
object BuildConfigInfo {
    fun versionName(container: AppContainer): String = container.versionName
}
