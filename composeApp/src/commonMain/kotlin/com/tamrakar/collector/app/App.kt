package com.tamrakar.collector.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tamrakar.collector.design.AppTheme
import com.tamrakar.collector.design.LocalThemeMode
import com.tamrakar.collector.editor.EditorScreen
import com.tamrakar.collector.editor.luminanceIsDark
import com.tamrakar.collector.library.LibraryScreen
import com.tamrakar.collector.settings.DiagnosticsScreen
import com.tamrakar.collector.settings.LicencesScreen
import com.tamrakar.collector.settings.SettingsScreen

val LocalGraph = staticCompositionLocalOf<AppGraph> { error("No AppGraph") }

@Composable
fun CollectorApp(graph: AppGraph) {
    val state = graph.state
    CompositionLocalProvider(LocalGraph provides graph) {
        AppTheme(graph.settings.value) {
            // The bars sit on the paper while editing, which can be light in a dark theme and the reverse.
            val paper = (state.screen as? Screen.Editor)?.editor?.document?.appearance?.background
            SystemBarIcons(paper?.let { Color(it).luminanceIsDark() } ?: LocalThemeMode.current.dark)
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                SharedTransitionLayout {
                    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                    AnimatedContent(
                        state.screen,
                        transitionSpec = { fadeIn(effects) togetherWith fadeOut(effects) },
                        contentKey = { it.name },
                    ) { screen ->
                        when (screen) {
                            Screen.Library -> LibraryScreen(state.library, this@SharedTransitionLayout, this)
                            is Screen.Editor -> EditorScreen(screen.editor, this@SharedTransitionLayout, this)
                            Screen.Settings -> SettingsScreen()
                            Screen.Diagnostics -> DiagnosticsScreen()
                            Screen.Licences -> LicencesScreen()
                        }
                    }
                }
                val snackbars = remember { SnackbarHostState() }
                LaunchedEffect(state.message) {
                    state.message?.let { snackbars.showSnackbar(it); state.messageShown() }
                }
                Box(Modifier.fillMaxSize()) {
                    SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp)) {
                        Snackbar(it, shape = RoundedCornerShape(24.dp), containerColor = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface)
                    }
                }
            }
        }
    }
}
