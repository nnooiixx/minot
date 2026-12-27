package fr.minot.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fr.minot.ai.appIn
import fr.minot.ai.sealed
import fr.minot.ui.theme.*
import fr.minot.web.*

// Sources

/** Sous la réponse : les sites lus, en une ligne. */
@Composable
internal fun SourceStrip(sources: List<Source>, open: () -> Unit) {
    Row(Modifier.padding(top = 10.dp).tile(colors.surfaceContainer, colors.outlineVariant, label = "Voir les sources", click = open).heightIn(min = 44.dp).padding(start = 10.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) { sources.take(4).forEach { Box(Modifier.clip(MaterialTheme.shapes.extraSmall).background(colors.surfaceContainer).padding(1.dp)) { SiteIcon(it) } } }
        Text(if (sources.size == 1) "1 page lue" else "${sources.size} pages lues", Modifier.padding(start = 10.dp, end = 10.dp), style = fonts.titleSmall)
        Mark(Glyph.NEXT, colors.outline, 12.dp)
    }
}

/** [focus] : source dont le numéro vient d’être touché, à partir de 0. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourceSheet(message: ChatMessage, focus: Int, compare: (() -> Unit)?, close: () -> Unit) {
    var expanded by remember { mutableIntStateOf(focus) }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(true), containerColor = colors.background, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sources", Modifier.weight(1f), style = fonts.headlineSmall)
                if (message.sources.size > 1 && compare != null) Secondary("Comparer", Glyph.MODELS) { compare() }
            }
            message.notice?.let { Text(it, style = fonts.bodySmall, color = colors.onSurfaceVariant) }
            // La source demandée passe en tête : inutile de la chercher.
            message.sources.withIndex().sortedBy { if (it.index == focus) -1 else it.index }.forEach { (i, source) -> SourceCard(i, source, expanded == i) { expanded = if (expanded == i) -1 else i } }
        }
    }
}

// Recherche approfondie

@Composable
internal fun QuestCard(steps: List<QuestStep>) {
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.surfaceContainer).border(1.dp, Leaf, MaterialTheme.shapes.large)) {
        Running()
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Mascot(Modifier.size(64.dp), if (steps.size > 1 && steps.dropLast(1).all { it.done }) Mood.THINKING else Mood.SEARCHING)
                Column { Text("Groak mène l’enquête", style = fonts.titleMedium); Text("${steps.sumOf { it.pages }} pages lues", style = fonts.bodySmall, color = colors.onSurfaceVariant) }
            }
            val now = steps.indexOfFirst { !it.done }
            steps.forEachIndexed { i, step ->
                Row(Modifier.heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { if (step.done) Mark(Glyph.CHECK, colors.secondary, 15.dp) else if (i == now) Loader(14.dp) else Box(Modifier.size(7.dp).background(colors.outlineVariant)) }
                    Text(step.label, Modifier.weight(1f).padding(horizontal = 10.dp), style = fonts.bodyMedium, color = if (i > now && now >= 0) colors.onSurfaceVariant else colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (step.done && step.pages > 0) Caption("+${step.pages}", colors.secondary)
                }
            }
        }
    }
}

// Météo

internal fun Sky.art(night: Boolean = false) = when (this) {
    Sky.CLEAR -> if (night) Sprite.MOON else Sprite.SUN; Sky.FAIR -> if (night) Sprite.NIGHTCLOUD else Sprite.SUNCLOUD
    Sky.CLOUDY, Sky.FOG -> Sprite.CLOUD; Sky.RAIN -> Sprite.RAIN; Sky.SNOW -> Sprite.SNOW; Sky.STORM -> Sprite.STORM
}

@Composable
internal fun WeatherCard(cast: Forecast) {
    var all by remember(cast) { mutableStateOf(cast.focus > 2) }
    val day = cast.days[cast.focus]
    val today = cast.focus == 0
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.surfaceContainer).border(1.dp, colors.outlineVariant, MaterialTheme.shapes.large)) {
        Stripe()
        Row(Modifier.padding(start = 18.dp, end = 16.dp, top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Caption(cast.place + if (today) "" else " · " + dayLabel(day.date, cast.focus), colors.secondary)
                Text(if (today) "${cast.now}°" else "${day.high}°", style = fonts.displayLarge)
                Text((if (today) cast.sky else day.sky).label.replaceFirstChar(Char::uppercase), style = fonts.titleMedium)
                Text("${day.low}° / ${day.high}° · Vent ${if (today) cast.wind else day.wind} km/h", style = fonts.bodySmall, color = colors.onSurfaceVariant)
            }
            Pixel((if (today) cast.sky else day.sky).art(today && cast.night), Modifier.size(96.dp))
        }
        if (today && cast.hours.size > 2) {
            Rule()
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 11.dp)) {
                cast.hours.forEach { h ->
                    Column(Modifier.width(52.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Caption("${h.hour} h"); Pixel(h.sky.art(h.hour >= 21 || h.hour < 7), Modifier.size(26.dp)); Text("${h.degrees}°", style = fonts.titleSmall)
                        if (cast.hours.any { (it.rain ?: 0) >= 20 }) Text(h.rain?.takeIf { it >= 20 }?.let { "$it %" }.orEmpty(), style = fonts.labelSmall, color = colors.secondary)
                    }
                }
            }
        }
        Rule()
        val low = cast.days.minOf { it.low }; val high = cast.days.maxOf { it.high }.coerceAtLeast(low + 1)
        Column(Modifier.clickable(onClickLabel = if (all) "Réduire" else "Voir toute la semaine") { all = !all }.padding(horizontal = 18.dp, vertical = 9.dp)) {
            (if (all) cast.days else cast.days.take(3)).forEachIndexed { i, d ->
                Row(Modifier.height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(dayLabel(d.date, i), Modifier.width(92.dp), style = if (i == cast.focus) fonts.titleSmall else fonts.bodyMedium, maxLines = 1)
                    Pixel(d.sky.art(), Modifier.size(22.dp))
                    Text("${d.low}°", Modifier.width(38.dp), style = fonts.bodySmall, color = colors.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    val rest = colors.outlineVariant
                    Canvas(Modifier.weight(1f).padding(horizontal = 9.dp).height(6.dp)) {
                        val span = (high - low).toFloat(); drawRect(rest)
                        val a = (d.low - low) / span; val b = (d.high - low) / span
                        val parts = 10
                        for (k in 0 until parts) { val x = k / parts.toFloat(); if (x + .5f / parts in a..maxOf(b, a + .1f)) drawRect(Bands[(4 - k / 2).coerceIn(0, 3)], Offset(size.width * x, 0f), Size(size.width / parts - 1.dp.toPx(), size.height)) }
                    }
                    Text("${d.high}°", Modifier.width(30.dp), style = fonts.titleSmall)
                }
            }
            if (!all && cast.days.size > 3) Text("Voir la semaine", Modifier.padding(top = 4.dp), style = fonts.bodySmall, color = colors.primary)
        }
        Text("Prévisions " + cast.source, Modifier.padding(start = 18.dp, bottom = 11.dp), style = fonts.labelSmall, color = colors.onSurfaceVariant)
    }
}

// Mini-applications

/** Remplace le code d’une page HTML : on veut l’utiliser, pas le lire. */
@Composable
internal fun AppCard(html: String, ready: Boolean, code: @Composable () -> Unit) {
    var running by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    val touch = rememberTouch()
    val name = remember(html) { Regex("(?is)<title>\\s*(.{1,60}?)\\s*</title>").find(html)?.groupValues?.get(1) ?: "Mini-appli" }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.surfaceContainer).border(1.dp, if (ready) Leaf else colors.outlineVariant, MaterialTheme.shapes.large)) {
        if (!ready) Running()
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Pixel(Sprite.CODE, Modifier.size(46.dp))
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(name, style = fonts.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (ready) "Isolée : ni Internet, ni accès à tes données" else "Groak code… ${html.lines().size} lignes", style = fonts.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        if (ready) {
            Box(Modifier.padding(horizontal = 14.dp)) { Primary("Lancer") { touch.confirm(); running = true } }
            TextButton(onClick = { shown = !shown }, modifier = Modifier.padding(horizontal = 6.dp)) { Text(if (shown) "Masquer le code" else "Voir le code", style = fonts.bodySmall) }
            if (shown) Box(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) { code() }
        }
    }
    if (running) AppRunner(name, html) { running = false }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun AppRunner(name: String, html: String, close: () -> Unit) = Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    var turn by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding()) {
        Bar(name, close) { Action(Glyph.REFRESH, "Relancer") { turn++ } }
        key(turn) {
            AndroidView({ context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    settings.setGeolocationEnabled(false)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                            if (request.url.scheme == "data") null else WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                        // Une page qui épuise la mémoire se ferme sans emporter Groak.
                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean { close(); return true }
                    }
                    loadDataWithBaseURL(null, sealed(html), "text/html", "utf-8", null)
                }
            }, Modifier.fillMaxSize(), onRelease = { it.destroy() })
        }
    }
}

// Suites proposées

internal data class Follow(val label: String, val order: String, val quest: Boolean = false)
/** Une seule touche pour continuer. Les propositions dépendent de ce que Groak vient de répondre. */
internal fun follows(answer: ChatMessage, question: ChatMessage?): List<Follow> = when {
    answer.card != null -> listOf(Follow("Demain", "Et demain ?"), Follow("Ce week-end", "Et ce week-end ?"), Follow("La semaine", "Et la semaine ?"))
    appIn(answer.text) != null -> listOf(Follow("Plus joli", "Améliore le style de l’application : plus joli, plus moderne, avec des animations."), Follow("Corriger", "Ça ne marche pas bien. Corrige les erreurs de l’application."))
    answer.text.length < 90 -> emptyList()
    else -> buildList {
        if (answer.text.length > 420) add(Follow("Plus court", "Redis-le en plus court, en trois phrases au maximum."))
        add(Follow("Plus simple", "Explique-le plus simplement, sans jargon."))
        if (question != null && !question.quest && question.files.isEmpty() && question.text.length in 12..300) add(Follow("Enquêter", question.text, true))
        add(Follow("Un exemple", "Donne-moi un exemple concret."))
        add(Follow("En anglais", "Traduis ta réponse en anglais."))
    }
}
@Composable
internal fun FollowRow(list: List<Follow>, enabled: Boolean, go: (Follow) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    list.forEach { f -> Row(Modifier.tile(colors.background, colors.outlineVariant, enabled = enabled) { go(f) }.heightIn(min = 40.dp).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        if (f.quest) Mark(Glyph.SEARCH, colors.primary, 13.dp); Text(f.label, style = fonts.titleSmall)
    } }
}

/** Un passage apporté d’une autre application attend dans le brouillon. */
internal fun quoted(text: String) = "« $text »\n\n"
internal val quotation = Regex("""(?s)^« .+ »\s*$""")
internal val quoteOrders = listOf("Expliquer" to "Explique ce texte simplement.", "Résumer" to "Résume ce texte en trois points.", "Traduire" to "Traduis ce texte en français, ou en anglais s’il est déjà en français.",
    "Répondre" to "Écris une réponse courte et naturelle à ce message.", "Corriger" to "Corrige les fautes de ce texte, sans le reformuler.")
