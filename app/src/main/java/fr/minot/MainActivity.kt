package fr.minot

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import fr.minot.ui.MinotApp

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<Incoming?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState==null) { incoming=read(intent); publishShortcuts(this) }
        (application as MinotApplication).downloads.resume()
        setContent { MinotApp(incoming,::smooth) { incoming=null } }
    }

    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        read(intent)?.let { incoming=it }
    }

    /** Demande le mode le plus fluide de l’écran, sans changer sa définition. Android garde le dernier mot. */
    private fun smooth(on:Boolean) {
        @Suppress("DEPRECATION") val screen=windowManager.defaultDisplay
        val now=screen.mode
        val best=screen.supportedModes.filter { it.physicalWidth==now.physicalWidth && it.physicalHeight==now.physicalHeight }.maxByOrNull { it.refreshRate }
        window.attributes=window.attributes.apply { preferredDisplayModeId=if(on && best!=null) best.modeId else 0 }
    }
}
