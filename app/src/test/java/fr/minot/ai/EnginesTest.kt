package fr.minot.ai

import org.junit.Assert.*
import org.junit.Test
import java.net.URL

class EnginesTest {
    @Test fun gpuComesFirstAndCpuIsAlwaysAvailable() {
        assertEquals(listOf(Accelerator.GPU, Accelerator.CPU), acceleratorPlan(false, true, null, emptySet()))
        assertEquals(listOf(Accelerator.CPU), acceleratorPlan(false, true, Accelerator.CPU, emptySet()))
        assertEquals(listOf(Accelerator.CPU), acceleratorPlan(false, false, Accelerator.GPU, emptySet()))
        assertEquals(listOf(Accelerator.CPU), acceleratorPlan(false, true, null, setOf(Accelerator.GPU, Accelerator.CPU)))
        assertEquals(listOf(Accelerator.NPU), acceleratorPlan(true, true, Accelerator.CPU, emptySet()))
    }
    @Test fun heatAndBatterySlowMinotDown() {
        val normal = paceFor(Vitals(), 8)
        assertTrue(normal.background && normal.threads == 6)
        assertFalse(paceFor(Vitals(thermal = 2), 8).background)
        assertTrue(paceFor(Vitals(thermal = 3), 8).maxOutputTokens < normal.maxOutputTokens)
        assertFalse(paceFor(Vitals(thermal = 4), 8).allowed)
        // La puce se bride, mais le téléphone n’est pas chaud : rien ne change.
        assertEquals(normal, paceFor(Vitals(thermal = 2, degrees = 33f), 8))
        assertTrue(paceFor(Vitals(thermal = 3, degrees = 34f), 8).smooth)
        assertFalse(paceFor(Vitals(thermal = 3, degrees = 40f), 8).smooth)
        assertEquals(3, Vitals(thermal = 0, degrees = 47f).heat); assertFalse(paceFor(Vitals(thermal = 4, degrees = 30f), 8).allowed)
        assertEquals("33 °C · Normale", Vitals(thermal = 2, degrees = 33f).warmth)
        assertNotNull(paceFor(Vitals(battery = 10), 8).notice)
        assertNull(paceFor(Vitals(battery = 10, charging = true), 8).notice)
        assertEquals(2, paceFor(Vitals(), 2).threads)
    }
    @Test fun whisperLibraryMatchesEveryCore() {
        assertEquals("minot_whisper", whisperLibrary(emptySet(), true))
        assertEquals("minot_whisper", whisperLibrary(setOf("asimddp", "asimdhp"), false))
        assertEquals("minot_whisper_v82", whisperLibrary(setOf("asimddp", "asimdhp"), true))
        assertEquals("minot_whisper_v86", whisperLibrary(setOf("asimddp", "asimdhp", "i8mm", "bf16"), true))
        assertEquals(setOf("fp"), cpuFeatures("Features\t: fp i8mm\nother: x\nFeatures\t: fp asimd\n"))
    }
    @Test fun silenceHallucinationsAreRemoved() {
        for (noise in listOf("...", " [Musique] ", "(bruit)", "Sous-titres réalisés par la communauté d'Amara.org", "♪ la la ♪")) assertEquals("", cleanTranscript(noise))
        assertEquals("Bonjour Minot.", cleanTranscript(" [bruit] Bonjour  Minot. "))
    }
    @Test fun tokenStaysOnHuggingFace() {
        assertTrue(mayReceiveToken(URL("https://huggingface.co/a/b")))
        for (url in listOf("http://huggingface.co/a", "https://cas-bridge.xethub.hf.co/a", "https://huggingface.co.evil.org/", "https://huggingface.co:8443/")) assertFalse(url, mayReceiveToken(URL(url)))
    }
    @Test fun npuPackagesNameTheirChip() {
        val npu = MinotModelCatalog.seed.filter { it.soc != null }
        assertTrue(npu.any { it.soc == "SM8750" })
        assertTrue(npu.all { it.fileName.contains(it.soc!!, true) && it.format.contains("NPU") })
    }
}
