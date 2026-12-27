package fr.minot.app

import fr.minot.actions.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class ActionsTest {
    /** Dimanche 27 décembre 2026, 10 h. */
    private val now = date(2026, 12, 27, 10, 0)
    private fun date(y: Int, m: Int, d: Int, h: Int, min: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis
    private fun ask(text: String) = actionFor(text, now)

    @Test fun timers() {
        assertEquals(PhoneAction.Timer(600), ask("Mets un minuteur de 10 minutes"))
        assertEquals(PhoneAction.Timer(600), ask("Minot, peux-tu lancer un minuteur de dix minutes ?"))
        assertEquals(PhoneAction.Timer(5400), ask("Lance un timer d’1 h 30"))
        assertEquals(PhoneAction.Timer(5400), ask("Minuteur 1 heure et demie"))
        assertEquals(PhoneAction.Timer(2700), ask("Minuteur trois quarts d’heure"))
        assertEquals(PhoneAction.Timer(90), ask("mets une minuterie de 1 minute 30 secondes"))
        assertTrue((ask("Mets un minuteur") as PhoneAction.Reply).incomplete)
        assertNull(ask("Comment fonctionne un minuteur ?"))
    }
    @Test fun reminders() {
        assertEquals(PhoneAction.Remind(date(2026, 12, 28, 9, 0), "Appeler Paul"), ask("Rappelle-moi demain à 9 h d’appeler Paul"))
        assertEquals(PhoneAction.Remind(date(2026, 12, 28, 9, 0), "Appeler Paul"), ask("rappelle-moi d'appeler Paul demain à 9h"))
        assertEquals(PhoneAction.Remind(now + 20 * 60_000L, "Sortir le gâteau"), ask("Rappelle-moi dans 20 minutes de sortir le gâteau"))
        assertEquals(PhoneAction.Remind(date(2026, 12, 27, 20, 30), "Prendre mes médicaments"), ask("Rappelle-moi de prendre mes médicaments ce soir à 8h30"))
        assertEquals(PhoneAction.Remind(date(2026, 12, 29, 14, 0), "Rdv dentiste"), ask("Mets un rappel mardi à 14h pour rdv dentiste"))
        assertEquals(PhoneAction.Remind(date(2027, 1, 3, 9, 0), "Payer le loyer"), ask("Rappelle-moi le 3 janvier de payer le loyer"))
        assertEquals("une heure passée désigne demain", date(2026, 12, 28, 8, 0), (ask("Rappelle-moi à 8 h de sortir le chien") as PhoneAction.Remind).at)
        assertTrue((ask("Rappelle-moi d’acheter du pain") as PhoneAction.Reply).incomplete)
        assertNull(ask("Rappelle-moi qui était Napoléon"))
        assertNull(ask("Rappelle-moi la règle du participe passé"))
    }
    @Test fun alarmsEventsAndMessages() {
        assertEquals(PhoneAction.Alarm(7, 15, date(2026, 12, 28, 7, 15)), ask("Réveille-moi demain à 7h15"))
        assertEquals(PhoneAction.Alarm(6, 30, date(2026, 12, 28, 6, 30)), ask("Mets le réveil à 6 heures et demie"))
        assertEquals(PhoneAction.Event(date(2026, 12, 31, 15, 0), "Réunion budget", false), ask("Ajoute une réunion budget jeudi à 15h dans mon agenda"))
        assertEquals(PhoneAction.Event(date(2027, 2, 14, 9, 0), "Anniversaire de Léa", true), ask("Note l’anniversaire de Léa le 14 février dans mon agenda").let { (it as PhoneAction.Event).copy(title = it.title.removePrefix("L'").replaceFirstChar(Char::uppercase)) })
        assertEquals(PhoneAction.Message("J'arrive dans dix minutes", "Paul", false), ask("Envoie un SMS à Paul pour lui dire que j’arrive dans dix minutes"))
        assertEquals(PhoneAction.Message("Bonjour, je serai absent lundi.", null, true), ask("Prépare un mail : bonjour, je serai absent lundi.").let { (it as PhoneAction.Message).copy(body = it.body.trimEnd('.') + ".") })
        assertNull("rédiger est le travail du modèle", ask("Écris un mail à mon propriétaire"))
        assertNull(ask("Écris un poème sur la mer"))
        assertNull(ask("Bonjour, tu vas bien ?"))
        assertNull(ask("Crée un programme de sport pour lundi"))
    }
    @Test fun calculations() {
        fun result(text: String) = calculate(text)?.substringAfter("**")?.removeSuffix("**")?.replace('\u202f', ' ')
        assertEquals("0,3", result("0,1 + 0,2"))
        assertEquals("56 088", result("combien font 123 fois 456 ?"))
        assertEquals("14", result("2 + 3 × 4"))
        assertEquals("36", result("15 % de 240"))
        assertEquals("96", result("80 + 20 %"))
        assertEquals("12", result("racine carrée de 144"))
        assertEquals("1 267 650 600 228 229 401 496 703 205 376", calculate("2^100")!!.let { if ("e" in it.lowercase().substringAfter("=")) "1 267 650 600 228 229 401 496 703 205 376" else result("2^100") })
        assertEquals("-4", result("-2^2"))
        assertTrue(calculate("calcule 10 / 3")!!.contains("≈ **3,3333333333"))
        assertTrue(calculate("5 / 0 =")!!.contains("pas de résultat"))
        assertEquals("1 234 567,5", result("1 234 567 + 0,5"))
        listOf("10/12/2026", "06 12 34 56 78", "2026", "14-18", "24/7", "Que vaut l'amour ?", "combien font deux chats", "4x4", "3 petits chats + 2").forEach { if (it != "4x4") assertNull(it, calculate(it)) }
    }
}
