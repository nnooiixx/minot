package fr.minot

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class WebMode(val label: String) { NEVER("Jamais"), ASK("Demander"), AUTO("Automatique") }

/** Qui fait la recherche. */
enum class Finder(val label: String) { FAST("Rapide"), PHONE("Sur le téléphone") }

data class Options(
    /** 0 auto, 1 clair, 2 sombre, 3 noir AMOLED. */
    val theme: Int = 0,
    val motion: Boolean = true,
    val haptics: Boolean = true,
    val web: WebMode = WebMode.ASK,
    val finder: Finder = Finder.FAST,
    val memory: Boolean = true,
    val summaries: Boolean = true,
    val preload: Boolean = true,
    val bargeIn: Boolean = true,
    val voice: String? = null,
    val rate: Float = 1f,
    /** Chercher dans la bibliothèque à chaque question. */
    val shelf: Boolean = false,
    /** Proposer minuteurs, rappels, agenda et brouillons. */
    val actions: Boolean = true,
    /** Laisser Groak choisir parmi les modèles installés. */
    val auto: Boolean = false,
    /** Proposer aussi les versions de test. */
    val betas: Boolean = BETA,
    /** Taille du contexte en jetons, 0 pour automatique. */
    val window: Int = 0,
    /** Laisser le modèle raisonner avant de répondre. */
    val think: Boolean = false,
    /** Suivre la réponse en cours dans une notification. */
    val live: Boolean = true,
    /** Outils du téléphone coupés. */
    val phoneOff: Set<String> = emptySet(),
    /** Relire chaque jour la liste publique des modèles. */
    val watch: Boolean = true,
    /** Retenir seul ce que l’utilisateur dit de lui, d’une discussion à l’autre. */
    val learn: Boolean = false,
    /** L’apprentissage a déjà été proposé. */
    val offered: Boolean = false,
    /** Donner l’heure et la ville avec chaque question. */
    val moment: Boolean = true,
)

/** Cette version est une bêta. */
internal val BETA = "-beta" in BuildConfig.VERSION_NAME

class Settings(context: Context, beta: Boolean = BETA) {
    val preferences: SharedPreferences = context.getSharedPreferences("minot_pixel", Context.MODE_PRIVATE)
    init {
        // Installer une bêta par-dessus la stable vaut accord pour les suivantes. Le choix fait ensuite est respecté.
        if (beta && !preferences.getBoolean("beta_joined", false)) preferences.edit { putBoolean("beta_joined", true); putBoolean("betas", true) }
    }
    private val mutable = MutableStateFlow(preferences.run {
        Options(getInt("mode", 0), getBoolean("motion", true), getBoolean("haptics", true),
            WebMode.entries.getOrElse(getInt("web", 1)) { WebMode.ASK }, Finder.entries.getOrElse(getInt("finder", 0)) { Finder.FAST },
            getBoolean("memory", true), getBoolean("summaries", true), getBoolean("preload", true), getBoolean("barge", true),
            getString("voice", null), getFloat("rate", 1f), getBoolean("shelf", false), getBoolean("actions", true), getBoolean("auto", false), getBoolean("betas", BETA), getInt("window", 0), getBoolean("think", false), getBoolean("live", true), getStringSet("phone_off", null).orEmpty().toSet(), getBoolean("watch", true), getBoolean("learn", false), getBoolean("learn_offered", false), getBoolean("moment", true))
    })
    val options = mutable.asStateFlow()

    fun update(change: (Options) -> Options) {
        val next = change(mutable.value)
        mutable.value = next
        preferences.edit {
            putInt("mode", next.theme); putBoolean("motion", next.motion); putBoolean("haptics", next.haptics); putInt("web", next.web.ordinal); putInt("finder", next.finder.ordinal)
            putBoolean("memory", next.memory); putBoolean("summaries", next.summaries); putBoolean("preload", next.preload)
            putBoolean("barge", next.bargeIn); putString("voice", next.voice); putFloat("rate", next.rate); putBoolean("shelf", next.shelf); putBoolean("actions", next.actions); putBoolean("auto", next.auto); putBoolean("betas", next.betas)
            putInt("window", next.window); putBoolean("think", next.think); putBoolean("live", next.live); putStringSet("phone_off", next.phoneOff); putBoolean("watch", next.watch)
            putBoolean("learn", next.learn); putBoolean("learn_offered", next.offered); putBoolean("moment", next.moment)
        }
    }
}
