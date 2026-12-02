package ps.ame.honeylab

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import ps.ame.honeylab.data.Repository
import ps.ame.honeylab.ui.AppNavHost
import ps.ame.honeylab.ui.theme.HoneyLabTheme
import ps.ame.honeylab.util.AppPrefs

val LocalRepo = staticCompositionLocalOf<Repository> { error("no repository") }
val LocalPrefs = staticCompositionLocalOf<AppPrefs> { error("no prefs") }

/**
 * AppCompatActivity (not ComponentActivity) so that AppCompatDelegate.setApplicationLocales() re-creates the
 * activity in the chosen language on every Android version.
 */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as HoneyLabApp
        setContent {
            var theme by remember { mutableStateOf(app.prefs.theme) }
            CompositionLocalProvider(LocalRepo provides app.repository, LocalPrefs provides app.prefs) {
                HoneyLabTheme(theme) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AppNavHost(
                            startAtLanguagePicker = !app.prefs.firstRunDone,
                            onThemeChanged = { theme = it; app.prefs.theme = it },
                        )
                    }
                }
            }
        }
    }
}
