package np.com.manjultamrakar.collector.app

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
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.unit.dp
import np.com.manjultamrakar.collector.design.AppTheme
import np.com.manjultamrakar.collector.design.LocalThemeMode
import np.com.manjultamrakar.collector.design.voices
import np.com.manjultamrakar.collector.editor.EditorScreen
import np.com.manjultamrakar.collector.editor.luminanceIsDark
import np.com.manjultamrakar.collector.library.LibraryScreen
import np.com.manjultamrakar.collector.settings.DiagnosticsScreen
import np.com.manjultamrakar.collector.settings.LicencesScreen
import np.com.manjultamrakar.collector.settings.SettingsScreen
import np.com.manjultamrakar.collector.sharing.LinksScreen
import np.com.manjultamrakar.collector.sharing.SharingDialogs

val LocalGraph = staticCompositionLocalOf<AppGraph> { error("No AppGraph") }

@Composable
fun CollectorApp(graph: AppGraph) {
    val state = graph.state
    CompositionLocalProvider(LocalGraph provides graph) {
        AppTheme(graph.settings.value) {
            val paper = (state.screen as? Screen.Editor)?.editor?.document?.appearance?.background
            SystemBarIcons(paper?.let { Color(it).luminanceIsDark() } ?: LocalThemeMode.current.dark)
            graph.text.install(voices(), LocalFontFamilyResolver.current)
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
                            Screen.Links -> LinksScreen(state.sharing)
                            Screen.Licences -> LicencesScreen()
                        }
                    }
                }
                SharingDialogs(state.sharing)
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
