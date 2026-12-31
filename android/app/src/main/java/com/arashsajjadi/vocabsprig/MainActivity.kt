package com.arashsajjadi.vocabsprig

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arashsajjadi.vocabsprig.data.Settings
import com.arashsajjadi.vocabsprig.ui.VocabSprigRoot
import com.arashsajjadi.vocabsprig.ui.theme.VocabSprigTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as VocabSprigApp).graph
        setContent {
            val settings by graph.settings.flow.collectAsStateWithLifecycle(Settings())
            VocabSprigTheme(settings.theme) {
                Surface { VocabSprigRoot(graph) }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) (application as VocabSprigApp).graph.speaker.stop()
        super.onDestroy()
    }
}
