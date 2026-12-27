package fr.minot.ui

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import fr.minot.ui.theme.Ember

@Composable
fun CallScreen(state: CallState, ask: WebAsk?, mouth: () -> Float, tap: () -> Unit, mute: () -> Unit, hangUp: () -> Unit, answer: (Boolean, Boolean) -> Unit, action: ActionAsk? = null, act: (Boolean) -> Unit = {}) {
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
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Caption("Conversation vocale", colors.primary)
        Spacer(Modifier.weight(1f))
        Mascot(Modifier.size(190.dp).clip(CircleShape).clickable(onClickLabel = "Interrompre Minot") { touch.confirm(); tap() }, when (state.phase) {
            Phase.Listening, Phase.Hearing -> Mood.LISTENING
            Phase.Thinking, Phase.Preparing, Phase.Off -> Mood.THINKING
            Phase.Speaking -> Mood.SPEAKING
            Phase.Muted -> Mood.SLEEPY
        }, mouth)
        Spacer(Modifier.height(26.dp))
        Level(if (state.phase == Phase.Listening || state.phase == Phase.Hearing) state.level else 0f)
        Spacer(Modifier.height(18.dp))
        Text(title, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = fonts.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(18.dp))
        Column(Modifier.heightIn(min = 110.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.heard.isNotBlank()) Text("« ${state.heard} »", style = fonts.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (state.said.isNotBlank()) Text(state.said, style = fonts.bodyLarge, textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis)
            state.error?.let { Text(it, style = fonts.bodyMedium, color = colors.error, textAlign = TextAlign.Center) }
        }
        state.notice?.let { Text(it, style = fonts.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center) }
        action?.let { ActionConsent(it, act) }
        ask?.let { WebConsent(it, answer) }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(38.dp)) {
            Round(if (state.phase == Phase.Muted) Glyph.MIC else Glyph.MUTE, if (state.phase == Phase.Muted) "Rouvrir le micro" else "Couper le micro", false) { touch.tick(); mute() }
            Round(Glyph.HANGUP, "Terminer", true) { touch.reject(); hangUp() }
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun Round(glyph: Glyph, label: String, end: Boolean, click: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(68.dp).clip(CircleShape).background(if (end) colors.error else colors.surfaceVariant).clickable(onClickLabel = label, role = Role.Button, onClick = click),
            contentAlignment = Alignment.Center) { Mark(glyph, if (end) colors.background else colors.onSurface, 28.dp) }
        Text(label, Modifier.padding(top = 8.dp), style = fonts.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun Level(value: Float) {
    val track = colors.surfaceVariant
    Canvas(Modifier.width(180.dp).height(12.dp).clearAndSetSemantics {}) {
        val step = size.width / 15
        repeat(15) { i -> drawRect(if (kotlin.math.abs(i - 7) <= value * 8 && value > .04f) Ember else track, Offset(i * step + step * .15f, 0f), Size(step * .7f, size.height)) }
    }
}
