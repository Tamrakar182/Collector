package np.com.manjultamrakar.collector.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import np.com.manjultamrakar.collector.model.CollectorJson
import np.com.manjultamrakar.collector.storage.DocumentStore

@Serializable
enum class Brightness { SYSTEM, LIGHT, DARK, AMOLED }

@Serializable
data class AppSettings(
    val theme: String = "tangerine",
    val brightness: Brightness = Brightness.SYSTEM,
    val snapping: Boolean = true,
    val diagnostics: Boolean = true,
    val inspector: Boolean = false,
    val listLayout: Boolean = false,
    val name: String = "",
) {
    companion object {
        const val WALLPAPER = "wallpaper"
    }
}

class SettingsStore(
    private val store: DocumentStore,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
) {
    var value by mutableStateOf(load())
        private set

    fun update(change: (AppSettings) -> AppSettings) {
        val next = change(value)
        value = next
        scope.launch(dispatcher) { store.putSetting(KEY, CollectorJson.encodeToString(AppSettings.serializer(), next)) }
    }

    private fun load(): AppSettings = try {
        store.setting(KEY)?.let { CollectorJson.decodeFromString(AppSettings.serializer(), it) } ?: AppSettings()
    } catch (_: IllegalArgumentException) {
        AppSettings()
    }

    private companion object {
        const val KEY = "app_settings"
    }
}
