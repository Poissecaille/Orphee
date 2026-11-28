package com.orphee.player.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.orphee.player.AppContainer

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer non fourni") }
