package fr.minot.ui

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

@Composable
fun CallScreen(state: CallState, ask: WebAsk?, mouth: () -> Float, tap: () -> Unit, mute: () -> Unit, hangUp: () -> Unit, answer: (Boolean, Boolean) -> Unit, action: ActionAsk? = null, act: (Boolean) -> Unit = {}, gate: Gate? = null, pass: (Boolean, Boolean) -> Unit = { _, _ -> }) {
    val touch = rememberTouch()
    val window = LocalActivity.current?.window
    // Le micro ne reste jamais ouvert en arrière-plan.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { hangUp() }
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(state.phase) { if (state.phase == Phase.Hearing || state.phase == Phase.Thinking) touch.tick() }
    val title = when (state.phase) {
        Phase.Off, Phase.Preparing -> "Je me prépare…"
        Phase.Listening -> "Je t’écoute"
        Phase.Hearing -> "Continue…"
        Phase.Thinking -> "Je réfléchis…"
        Phase.Speaking -> "Touche-moi ou parle pour m’interrompre"
        Phase.Muted -> "Micro coupé"
    }
    val hearing = state.phase == Phase.Listening || state.phase == Phase.Hearing
    Box(Modifier.fillMaxSize()) {
        // La houle suit ta voix, puis celle de Minot.
        val level by rememberUpdatedState(state.level)
        Swell(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(300.dp)) { if (hearing) level else if (state.phase == Phase.Speaking) mouth() else 0f }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Caption("Conversation vocale", colors.primary)
            Text(title, Modifier.padding(top = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = fonts.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.weight(1f))
            Mascot(Modifier.size(260.dp).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClickLabel = "Interrompre Minot") { touch.confirm(); tap() }, when (state.phase) {
                Phase.Listening, Phase.Hearing -> Mood.LISTENING
                Phase.Thinking, Phase.Preparing, Phase.Off -> Mood.THINKING
                Phase.Speaking -> Mood.SPEAKING
                Phase.Muted -> Mood.SLEEPY
            }, if (hearing) ({ level }) else mouth)
            Column(Modifier.padding(top = 20.dp).heightIn(min = 120.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.heard.isNotBlank()) Text("« ${state.heard} »", style = fonts.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (state.said.isNotBlank()) Text(state.said, style = fonts.titleLarge, textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis)
                state.error?.let { Text(it, style = fonts.bodyMedium, color = colors.error, textAlign = TextAlign.Center) }
                state.notice?.let { Text(it, style = fonts.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center) }
            }
            action?.let { ActionConsent(it, act) }
            ask?.let { WebConsent(it, answer) }
            gate?.let { GateCard(it, pass) }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Round(if (state.phase == Phase.Muted) Glyph.MIC else Glyph.MUTE, if (state.phase == Phase.Muted) "Rouvrir le micro" else "Couper le micro", false) { touch.tick(); mute() }
                Round(Glyph.HANGUP, "Terminer", true) { touch.reject(); hangUp() }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun RowScope.Round(glyph: Glyph, label: String, end: Boolean, click: () -> Unit) {
    val ink = if (end) colors.background else colors.onSurface
    Column(Modifier.weight(1f).tile(if (end) colors.error else colors.surfaceContainer, if (end) colors.error else colors.outlineVariant, label = label, role = Role.Button, click = click).padding(vertical = 13.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) { Mark(glyph, ink, 24.dp); Text(label, style = fonts.titleSmall, color = ink) }
}
