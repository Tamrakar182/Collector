package com.tamrakar.collector

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.tamrakar.collector.app.CollectorApp
import com.tamrakar.collector.app.sharedPhotos

class MainActivity : ComponentActivity() {
    private val graph by lazy { (application as CollectorApplication).graph }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { graph.state.library.collections == null }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { CollectorApp(graph) }
        // Not when recreated: the same photos would be added again.
        if (savedInstanceState == null) receive(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent) {
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!fromHistory) sharedPhotos(this, intent).let { if (it.isNotEmpty()) graph.state.receive(it) }
    }

    override fun onStop() {
        super.onStop()
        graph.state.onStop()
    }
}
