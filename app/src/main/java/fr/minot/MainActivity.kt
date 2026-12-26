package fr.minot

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import fr.minot.ui.MinotApp
import fr.minot.web.WebPlan
import fr.minot.web.plan

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState==null) receive(intent)
        setContent { MinotApp(incoming) { incoming=null } }
    }

    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(data:Intent) {
        if (data.action!=Intent.ACTION_SEND || data.type!="text/plain") return
        val raw=runCatching { data.getStringExtra(Intent.EXTRA_TEXT) }.getOrNull() ?: return
        if (raw.length>4096) return
        // Ignore the sending app's commentary. Only prepare an editable link, never a request.
        incoming=(plan(raw) as? WebPlan.Pages)?.urls?.firstOrNull()?.toString()
    }
}
