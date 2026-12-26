package fr.minot.voice

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class VoiceTest {
    private val random = Random(4)
    private fun frame(level: Float) = Frame(FloatArray(320) { (sin(2 * PI * 200 * it / 16000) * level * 1.414).toFloat() + (random.nextFloat() - .5f) * .002f })
    private fun Listener.feed(ms: Int, level: Float, strict: Boolean = false): List<FloatArray> = (0 until ms / 20).mapNotNull { push(frame(level), strict) }

    @Test fun aSentenceStartsAndEndsAlone() {
        val ear = Listener()
        assertTrue(ear.feed(2000, .001f).isEmpty())
        assertTrue(ear.feed(1500, .08f).isEmpty())
        assertTrue(ear.talking)
        assertTrue(ear.feed(400, .001f).isEmpty())   // pause au milieu de la phrase
        assertTrue(ear.feed(800, .08f).isEmpty())
        val sound = ear.feed(1500, .001f).single()
        assertTrue(sound.size / 16 in 3000..4200)
        assertFalse(ear.talking)
    }
    @Test fun clicksAndSteadyNoiseAreIgnored() {
        val ear = Listener()
        ear.feed(1000, .001f)
        ear.feed(40, .3f); ear.feed(500, .001f)
        assertFalse(ear.talking)
        val fan = Listener()
        repeat(150) { fan.feed(20, .001f + it * .0002f) }
        fan.feed(4000, .03f)
        assertFalse(fan.talking)
    }
    @Test fun echoDoesNotInterruptButAClearVoiceDoes() {
        val ear = Listener()
        ear.feed(1000, .001f, true)
        ear.feed(3000, .02f, true)
        assertFalse(ear.talking)
        ear.feed(500, .2f, true)
        assertTrue(ear.talking)
    }
    @Test fun endlessSpeechIsCut() { assertEquals(1, Listener(maxSeconds = 3).feed(3600, .1f).size) }

    @Test fun sentencesAreSpokenWhileTheyArrive() {
        val phrases = Phrases()
        val text = "Bonjour à toi ! M. Dupont vaut 3.5 euros. **Voici** la [source](https://a.org) [1].\n```kt\nval x = 1.\n```\n- Un point\n| a | b |\n|---|---|\nFin"
        val out = text.chunked(3).flatMap { phrases.add(it) } + phrases.finish()
        assertEquals(listOf("Bonjour à toi !", "M. Dupont vaut 3.5 euros.", "Voici la source.", "Le code est affiché à l’écran.", "Un point", "a b", "Fin"), out)
    }
    @Test fun longSentencesAreCutAtAComma() {
        assertTrue(Phrases().add("Il était une fois un petit port, ".repeat(9)).isNotEmpty())
    }
    @Test fun spokenOrders() {
        assertEquals(Command.STOP, command("Minot, arrête !"))
        assertEquals(Command.HANG_UP, command("Au revoir Minot."))
        assertNull(command("Arrête de fumer, comment faire ?"))
        assertEquals(true, consent("Oui, vas-y."))
        assertEquals(false, consent("Non, pas la peine"))
        assertNull(consent("Quelle est la capitale de l'Italie, déjà, s'il te plaît ?"))
    }
    @Test fun mouthFollowsTheSound() {
        val envelope = Envelope(16000, android.media.AudioFormat.ENCODING_PCM_16BIT, 1)
        fun tone(level: Int, ms: Int) = ByteArray(ms * 32) { i -> val v = if (i / 2 % 2 == 0) level else -level; if (i % 2 == 0) v.toByte() else (v shr 8).toByte() }
        envelope.add(tone(0, 200)); envelope.add(tone(9000, 200))
        assertEquals(0f, envelope.at(50)!!, .01f)
        assertTrue(envelope.at(300)!! > .8f)
        assertNull(envelope.at(900))
    }
    @Test fun storeIsBounded() {
        val store = FloatStore(20_000)
        repeat(100) { store.add(FloatArray(320) { .5f }) }
        assertTrue(store.full && store.toArray().size == 20_000 && store.peak == .5f)
    }
}
