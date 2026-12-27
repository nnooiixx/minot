package fr.minot

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import fr.minot.ui.Sprite
import fr.minot.ui.spriteBitmap
import fr.minot.web.WebPlan
import fr.minot.web.plan

sealed interface Incoming {
    data class Link(val url: String) : Incoming
    /** Texte sélectionné ou partagé : il remplit le brouillon, sans jamais partir seul. */
    data class Text(val text: String) : Incoming
    data class Files(val uris: List<Uri>) : Incoming
    data class Shortcut(val kind: Quick) : Incoming
    /** Ouvre le détecteur de modèles, depuis la notification. */
    data object Detector : Incoming
}
enum class Quick(val label: String, internal val art: Sprite) {
    CHAT("Nouvelle discussion", Sprite.WRITE),
    VOICE("Parler", Sprite.MIC),
    PHOTO("Prendre une photo", Sprite.STAR),
    PRIVATE("Discussion privée", Sprite.WAVE);
    val action get() = "fr.minot.action.$name"
}

/** Entrée réservée au widget et aux raccourcis. Elle n’est pas exportée : une autre application ne peut pas ouvrir le micro. */
private const val ENTRY = "fr.minot.QuickEntry"

internal fun quickIntent(context: Context, kind: Quick): Intent = Intent(kind.action).setComponent(ComponentName(context.packageName, ENTRY))
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

internal fun read(intent: Intent): Incoming? {
    if (intent.component?.className == ENTRY) return Quick.entries.firstOrNull { it.action == intent.action }?.let { Incoming.Shortcut(it) }
    val type = intent.type.orEmpty()
    return when (intent.action) {
        Intent.ACTION_SEND -> if (type == "text/plain" && !intent.hasExtra(Intent.EXTRA_STREAM)) {
            // Ignore the sending app's commentary. Only prepare an editable link, never a request.
            runCatching { intent.getStringExtra(Intent.EXTRA_TEXT) }.getOrNull()?.let { text ->
                text.takeIf { it.length <= 4096 }?.let { (plan(it) as? WebPlan.Pages)?.urls?.firstOrNull()?.toString() }?.let { Incoming.Link(it) } ?: passage(text)
            }
        } else runCatching { IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) }.getOrNull()?.let { files(listOf(it)) }
        fr.minot.ai.CatalogWatch.OPEN -> Incoming.Detector
        Intent.ACTION_PROCESS_TEXT -> passage(runCatching { intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString() }.getOrNull())
        Intent.ACTION_SEND_MULTIPLE -> runCatching { IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) }.getOrNull()?.let { files(it) }
        else -> null
    }
}
private fun passage(text: String?): Incoming? = text?.trim()?.take(12_000)?.takeIf { it.isNotEmpty() }?.let { Incoming.Text(it) }
/** Refuse les adresses internes : une application ne doit pas faire lire à Groak ses propres fichiers. */
private fun files(uris: List<Uri>): Incoming? = uris.filter { it.scheme == "content" && it.authority?.startsWith(BuildConfig.APPLICATION_ID) != true }
    .take(3).takeIf { it.isNotEmpty() }?.let { Incoming.Files(it) }

internal fun publishShortcuts(context: Context) {
    val main = ComponentName(context, MainActivity::class.java)
    runCatching {
        ShortcutManagerCompat.setDynamicShortcuts(context, Quick.entries.mapIndexed { rank, kind ->
            ShortcutInfoCompat.Builder(context, "minot-${kind.name.lowercase()}").setActivity(main).setShortLabel(kind.label).setRank(rank)
                .setIcon(IconCompat.createWithBitmap(spriteBitmap(kind.art, 144, 0xFF0C1F14.toInt()))).setIntent(quickIntent(context, kind)).build()
        })
    }
}
