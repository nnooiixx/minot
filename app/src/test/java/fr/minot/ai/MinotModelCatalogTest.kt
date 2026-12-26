package fr.minot.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MinotModelCatalogTest {
    @Test
    fun seedCatalogIsUniqueAndDownloadable() {
        val models = MinotModelCatalog.seed
        assertTrue(models.size >= 25)
        assertEquals(models.size, models.map { it.id }.distinct().size)
        assertEquals(models.size, models.map { it.fileName }.distinct().size)
        models.forEach { model ->
            assertTrue(model.url.startsWith("https://"))
            assertTrue(model.sizeBytes > 0L)
            assertEquals(64, model.sha256.length)
            assertTrue(model.recommendedRamBytes >= model.sizeBytes)
        }
    }

    @Test
    fun defaultModelsHaveExpectedRoles() {
        assertEquals(ModelRole.TRANSCRIPTION, MinotModelCatalog.seed.first { it.id == "whisper-tiny" }.role)
        assertEquals(ModelRole.CONVERSATION, MinotModelCatalog.seed.first { it.id == "qwen-06b" }.role)
        assertTrue(MinotModelCatalog.conversationRepoIds.isNotEmpty())
    }
}
