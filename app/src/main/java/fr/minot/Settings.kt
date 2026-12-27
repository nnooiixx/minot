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
    /** Laisser Minot choisir parmi les modèles installés. */
    val auto: Boolean = false,
    /** Proposer aussi les versions de test. */
    val betas: Boolean = BuildConfig.APPLICATION_ID.contains(".test"),
    /** Taille du contexte en jetons, 0 pour automatique. */
    val window: Int = 0,
    /** Laisser le modèle raisonner avant de répondre. */
    val think: Boolean = false,
)

class Settings(context: Context) {
    val preferences: SharedPreferences = context.getSharedPreferences("minot_pixel", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(preferences.run {
        Options(getInt("mode", 0), getBoolean("motion", true), getBoolean("haptics", true),
            WebMode.entries.getOrElse(getInt("web", 1)) { WebMode.ASK }, Finder.entries.getOrElse(getInt("finder", 0)) { Finder.FAST },
            getBoolean("memory", true), getBoolean("summaries", true), getBoolean("preload", true), getBoolean("barge", true),
            getString("voice", null), getFloat("rate", 1f), getBoolean("shelf", false), getBoolean("actions", true), getBoolean("auto", false), getBoolean("betas", BuildConfig.APPLICATION_ID.contains(".test")), getInt("window", 0), getBoolean("think", false))
    })
    val options = mutable.asStateFlow()

    fun update(change: (Options) -> Options) {
        val next = change(mutable.value)
        mutable.value = next
        preferences.edit {
            putInt("mode", next.theme); putBoolean("motion", next.motion); putBoolean("haptics", next.haptics); putInt("web", next.web.ordinal); putInt("finder", next.finder.ordinal)
            putBoolean("memory", next.memory); putBoolean("summaries", next.summaries); putBoolean("preload", next.preload)
            putBoolean("barge", next.bargeIn); putString("voice", next.voice); putFloat("rate", next.rate); putBoolean("shelf", next.shelf); putBoolean("actions", next.actions); putBoolean("auto", next.auto); putBoolean("betas", next.betas)
            putInt("window", next.window); putBoolean("think", next.think)
        }
    }
}
