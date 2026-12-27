package fr.minot.ai

object MinotModelCatalog {
    const val WHISPER_REPO = "ggerganov/whisper.cpp"
    const val FRENCH_WHISPER = "bofenghuang/whisper-large-v3-distil-fr-v0.2"
    private const val LITERT_AUTHOR = "litert-community"

    /** Petit modèle facultatif, sous licence Apache 2.0, qui compare le sens des textes. */
    val meaning = AiModel(
        id = "meaning", name = "Recherche par le sens", fileName = "embeddinggemma-2-text-270m.litertlm",
        url = "https://huggingface.co/$LITERT_AUTHOR/embeddinggemma-2-text-270m-litert-lm/resolve/main/embeddinggemma-2-text-270m.litertlm",
        sizeBytes = 164_626_432L, sha256 = "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb",
        description = "EmbeddingGemma 2 retrouve un passage même si tu utilises d’autres mots.", role = ModelRole.MEANING,
        format = "LiteRT-LM · CPU", source = "$LITERT_AUTHOR/embeddinggemma-2-text-270m-litert-lm",
        repoId = "$LITERT_AUTHOR/embeddinggemma-2-text-270m-litert-lm", recommendedRamBytes = 1_073_741_824L,
    )

    private class Sheet(val billions: Double, val born: String, val fans: Long, val french: Boolean?)
    /** Fiches des modèles d’origine, relevées fin 2026. Elles servent hors ligne : la synchronisation les remplace. */
    private val sheets = mapOf(
        "gemma-4-E2B-it-litert-lm" to Sheet(5.12, "2026-03-02", 2_211_000, null),
        "gemma-4-E4B-it-litert-lm" to Sheet(8.00, "2026-03-02", 3_066_000, null),
        "Qwen2.5-1.5B-Instruct" to Sheet(1.54, "2024-09-17", 3_029_000, false),
        "Qwen3-0.6B" to Sheet(0.75, "2025-04-27", 9_385_000, null),
        "DeepSeek-R1-Distill-Qwen-1.5B" to Sheet(1.78, "2025-01-20", 518_000, null),
        "Phi-4-mini-instruct" to Sheet(3.84, "2025-02-19", 315_000, true),
        "Qwen3.5-4B" to Sheet(4.66, "2026-02-27", 3_396_000, null),
        "Qwen3.5-2B" to Sheet(2.27, "2026-02-28", 2_369_000, null),
        "SmolLM3-3B" to Sheet(3.08, "2025-07-08", 181_000, true),
        "LFM3-1.7B-LiteRT" to Sheet(1.73, "2026-10-23", 204_000, true),
        "gemma-3-270m-it" to Sheet(0.27, "2025-08-14", 0, null),
        "Gemma3-1B-IT" to Sheet(1.00, "2025-03-12", 0, null),
    )
    private fun described(model: AiModel): AiModel {
        val repo = if (!model.long) model.repoId.substringAfter('/') else model.repoId.substringAfter('/').replace("-GGUF", "-litert-lm")
        val sheet = sheets[repo]?.takeIf { model.role == ModelRole.CONVERSATION } ?: return model
        return model.copy(billions = sheet.billions, born = HubSheet.time(sheet.born + "T00:00:00"), fans = sheet.fans, french = sheet.french)
    }

    val seed: List<AiModel> = listOf(
        meaning,
        whisper(
            "whisper-tiny", "Whisper Tiny", "ggml-tiny.bin", 77_691_713L,
            "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21",
            "POUR COMMENCER",
        ),
        whisper(
            "whisper-tiny-q5", "Whisper Tiny Q5", "ggml-tiny-q5_1.bin", 32_152_673L,
            "818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7",
            "LE PLUS LÉGER",
        ),
        whisper(
            "whisper-base", "Whisper Base", "ggml-base.bin", 147_951_465L,
            "60ed5bc3dd14eea856493d334349b405782ddcaf0028d4b5df4088345fba2efe",
        ),
        whisper(
            "whisper-small-q5", "Whisper Small Q5", "ggml-small-q5_1.bin", 190_085_487L,
            "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb",
        ),
        whisper(
            "whisper-small", "Whisper Small", "ggml-small.bin", 487_601_967L,
            "1be3a9b2063867b937e64e2ec7483364a79917e157fa98c5d94b5c1fffea987b",
        ),
        whisper(
            "whisper-medium-q5", "Whisper Medium Q5", "ggml-medium-q5_0.bin", 539_212_467L,
            "19fea4b380c3a618ec4723c3eef2eb785ffba0d0538cf43f8f235e7b3b34220f",
        ),
        whisper(
            "whisper-turbo-q5", "Whisper Turbo Q5", "ggml-large-v3-turbo-q5_0.bin", 574_041_195L,
            "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2",
            "RECOMMANDÉ",
        ),
        whisper(
            "whisper-turbo-q8", "Whisper Turbo Q8", "ggml-large-v3-turbo-q8_0.bin", 874_188_075L,
            "317eb69c11673c9de1e1f0d459b253999804ec71ac4c23c17ecf5fbe24e259a1",
        ),
        whisper(
            "whisper-turbo", "Whisper Large v3 Turbo", "ggml-large-v3-turbo.bin", 1_624_555_275L,
            "1fc70f774d38eb169993ac391eea357ef47c88757ef72ee5943879b7e8e2bc69",
            "HAUTE QUALITÉ",
        ),
        whisper(
            "whisper-large-v3-q5", "Whisper Large v3 Q5", "ggml-large-v3-q5_0.bin", 1_081_140_203L,
            "d75795ecff3f83b5faa89d1900604ad8c780abd5739fae406de19f23ecd98ad1",
        ),
        whisper(
            "whisper-large-v3", "Whisper Large v3", "ggml-large-v3.bin", 3_095_033_483L,
            "64d182b440b98d5203c4f9bd541544d84c605196c4f7b845dfa11fb23594d1e2",
            "TRÈS LOURD",
        ),
        whisper(
            "whisper-french-q5", "Whisper Français Q5", "whisper-large-v3-distil-fr-q5_0.bin", 537_819_875L, "785404fd5bd992de0363b7c242a6a6061d0674e4f58e3fbd6135d8faf912637e", "FRANÇAIS",
        ).copy(url = "https://huggingface.co/$FRENCH_WHISPER/resolve/main/ggml-model-q5_0.bin", source = FRENCH_WHISPER, repoId = FRENCH_WHISPER,
            description = "Whisper large v3 allégé et entraîné pour le français."),
        chat(
            "gemma-270m", "Gemma 3 270M", "gemma-3-270m-it", "gemma3-270m-it-q8.litertlm",
            304_005_120L, "757e9119fa5bd667a2774fb470ac4afcd3190a21c677f8e69a5d6bc908abdd63",
            "ULTRA LÉGER", gated = true,
        ),
        chat(
            "qwen-06b-dynamic", "Qwen3 0.6B Dynamic", "Qwen3-0.6B", "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
            343_490_560L, "bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0",
            "RAPIDE",
        ),
        chat(
            "qwen-06b", "Qwen3 0.6B", "Qwen3-0.6B", "Qwen3-0.6B.litertlm",
            613_722_264L, "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108",
            "POUR COMMENCER",
        ),
        chat(
            "gemma-1b", "Gemma 3 1B", "Gemma3-1B-IT", "gemma3-1b-it-int4.litertlm",
            584_417_280L, "1325ae366d31950f137c9c357b9fa89448b176d76998180c08ceaca78bba98be",
            "ÉQUILIBRÉ", gated = true,
        ),
        chat(
            "qwen-15b", "Qwen2.5 1.5B", "Qwen2.5-1.5B-Instruct",
            "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
            1_597_922_856L, "c4a9b7289365ab80fe599b844b77ad253eb3c53fb0e5d963d699146a6f01255e",
            "PLUS PUISSANT",
        ),
        chat(
            "deepseek-15b", "DeepSeek R1 1.5B", "DeepSeek-R1-Distill-Qwen-1.5B",
            "DeepSeek-R1-Distill-Qwen-1.5B_multi-prefill-seq_q8_ekv4096.litertlm",
            1_833_451_520L, "69b35f01759eed765641ab4af589bbe98131fd2825662a086d9037409b8c1295",
            "RAISONNEMENT", experimental = true,
        ),
        chat(
            "lfm3-17b", "LFM3 1.7B", "LFM3-1.7B-LiteRT", "LFM3-1.7B_mixed_int4_ekv4096.litertlm",
            1_441_693_696L, "662dd1c3d844081ccfaaac8ee26daf477788f08aedbc7588d52465296064de64",
            "NOUVEAU", experimental = true,
        ),
        chat(
            "minicpm5-2b", "MiniCPM5 2B", "MiniCPM5-2B", "MiniCPM5-2B_int4.litertlm",
            1_553_670_064L, "05b78bb57dd5ded8a76907cc953cbc57d6261ee9fa66fbfca21ae677a897da45",
            "NOUVEAU", experimental = true,
        ),
        chat(
            "smollm3-3b", "SmolLM3 3B", "SmolLM3-3B", "SmolLM3-3B_q4_block32_ekv4096.litertlm",
            2_004_664_320L, "7ff3bf595a29cc8784d0cb6f68325922e70c2e5f3ac2e0050eb6a0bd5290468c",
            "NOUVEAU", experimental = true,
        ),
        chat(
            "qwen35-2b", "Qwen3.5 2B", "Qwen3.5-2B", "Qwen3.5-2B_int8.litertlm",
            2_119_843_840L, "c2438cb9c050220e667366b4beeca4daac56e693b226420674f53fc40f007c49",
            "2026", experimental = true,
        ),
        chat(
            "gemma4-e2b", "Gemma 4 E2B", "gemma-4-E2B-it-litert-lm", "gemma-4-E2B-it.litertlm",
            2_481_831_936L, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415",
            "GEMMA 4", experimental = true, vision = true,
        ),
        chat(
            "qwen35-4b", "Qwen3.5 4B", "Qwen3.5-4B", "Qwen3.5-4B_mixed_int4.litertlm",
            2_754_166_784L, "878e5d1926ecc4930e24c62de43a7038edeeb0c57446231086b139892984a5fd",
            "2026", experimental = true,
        ),
        chat(
            "gemma4-e4b", "Gemma 4 E4B", "gemma-4-E4B-it-litert-lm", "gemma-4-E4B-it.litertlm",
            3_486_040_064L, "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d",
            "TRÈS LOURD", experimental = true, vision = true,
        ),
        long("gemma4-e4b-128k", "Gemma 4 E4B 128k", "gemma-4-E4B-it-GGUF", "gemma-4-E4B-it-Q4_0.gguf",
            4_590_807_392L, "a555b900214b477d8880e7832e0b8925e139b0159640036b09fe472b6f2097f2", 10_000_000_000L),
        eyes("gemma4-e4b-128k", "Gemma 4 E4B", "gemma-4-E4B-it-GGUF", "mmproj-gemma-4-E4B-it-Q8_0.gguf", 559_874_848L, "9257f21a0f5358204b4a612cff83fad2e56412f4f607f0049331ce60c0cf9d34"),
        long("gemma4-e2b-128k", "Gemma 4 E2B 128k", "gemma-4-E2B-it-GGUF", "gemma-4-E2B-it-Q4_0.gguf",
            2_841_481_184L, "8e30dff3ac4c8434c49a7036fa15564bdbb6044e42bf04550bf1a096ad7e6a52", 7_000_000_000L),
        eyes("gemma4-e2b-128k", "Gemma 4 E2B", "gemma-4-E2B-it-GGUF", "mmproj-gemma-4-E2B-it-Q8_0.gguf", 557_368_096L, "042cc2561806cd3b5cb5efb25cab76911e3100c43cc09d854904f921924b1429"),
        boost("gemma4-e4b-128k", "Gemma 4 E4B", "gemma-4-E4B-it-GGUF", "mtp-gemma-4-E4B-it-Q4_0.gguf", 59_678_240L, "d19a11e4fd5019967d9296f77f4d3e139c8903909f70c3a9cf009c9af4b9b88d"),
        boost("gemma4-e2b-128k", "Gemma 4 E2B", "gemma-4-E2B-it-GGUF", "mtp-gemma-4-E2B-it-Q4_0.gguf", 59_235_872L, "718d3a44057924d5840c65a0aeedf7929366adeeda92a2006955ccabaf645ef4"),
        chat(
            "phi4-mini", "Phi-4 Mini", "Phi-4-mini-instruct",
            "Phi-4-mini-instruct_multi-prefill-seq_q8_ekv4096.litertlm",
            3_910_090_752L, "7764d4deb53800578307be33039476b38a6c370fff71bedb3c0552563e23ab02",
            "TRÈS LOURD", experimental = true,
        ),
        chat(
            "qwen35-2b-vl", "Qwen3.5 2B Vision", "Qwen3.5-2B", "Qwen3.5-2B-VL_int8.litertlm",
            3_152_429_056L, "90ece8de37537b757ef21075a7d17c14bc11ac29793dada058a5be7c3fe03ccc",
            "VISION", experimental = true, vision = true,
        ),
        chat(
            "fastvlm-05b", "FastVLM 0.5B", "FastVLM-0.5B", "FastVLM-0.5B.litertlm",
            1_156_342_768L, "ccba1e8bfa0bab78345f5d009fdffd20bd8c907cf39b4bc632e391b0a96f3b18",
            "VISION", experimental = true, vision = true,
        ),
        chat(
            "fastvlm-05b-sm8750", "FastVLM 0.5B · NPU", "FastVLM-0.5B", "FastVLM-0.5B.qualcomm.sm8750.litertlm",
            943_226_880L, "bb3625f0d887927b01a6f8a3444580514b6165e09a8eb1af276cc14ed22d783e",
            "NPU", experimental = true, vision = true, soc = "SM8750",
        ),
        chat(
            "fastvlm-05b-sm8850", "FastVLM 0.5B · NPU", "FastVLM-0.5B", "FastVLM-0.5B.qualcomm.sm8850.litertlm",
            942_374_912L, "0eb6860d5c3800dc02c86515a54387f0d8289e5096db291ff6e4a993e312b482",
            "NPU", experimental = true, vision = true, soc = "SM8850",
        ),
        chat(
            "gemma-1b-sm8750", "Gemma 3 1B · NPU", "Gemma3-1B-IT", "Gemma3-1B-IT_q4_ekv1280_sm8750.litertlm",
            689_291_264L, "1904ceff9591e7a140df3a672c800e8e7bee8337526484b00f69ccef4fa2d60a",
            "NPU", experimental = true, soc = "SM8750", gated = true,
        ),
        chat(
            "gemma-1b-sm8850", "Gemma 3 1B · NPU", "Gemma3-1B-IT", "Gemma3-1B-IT_q4_ekv1280_sm8850.litertlm",
            693_747_712L, "fda5dca0e8c1c6f65ca5625c326ff79920c7eb82625a0c6515ae4f5711957b1f",
            "NPU", experimental = true, soc = "SM8850", gated = true,
        ),
        chat(
            "gemma-270m-sm8750", "Gemma 3 270M · NPU", "gemma-3-270m-it", "gemma3-270m-it-q8.qualcomm.sm8750.litertlm",
            461_340_672L, "bfbb6c28112aa4bc8d954fb68c6587fab0cbc228c5e15cae4990eeecf1b652e3",
            "NPU", experimental = true, soc = "SM8750", gated = true,
        ),
        chat(
            "gemma-270m-sm8850", "Gemma 3 270M · NPU", "gemma-3-270m-it", "gemma3-270m-it-q8.qualcomm.sm8850.litertlm",
            463_011_840L, "b032a3052dcff6d1b7a45325f5198fb775b97c7e064d97552ddb95712758ab2b",
            "NPU", experimental = true, soc = "SM8850", gated = true,
        ),
    ).map(::described)

    val conversationRepoIds: List<String> = seed
        .filter { it.role == ModelRole.CONVERSATION && !it.long }
        .map { it.repoId }
        .distinct()

    private fun whisper(
        id: String,
        name: String,
        fileName: String,
        size: Long,
        sha256: String,
        badge: String? = null,
    ) = AiModel(
        id = id,
        name = name,
        fileName = fileName,
        url = "https://huggingface.co/$WHISPER_REPO/resolve/main/$fileName",
        sizeBytes = size,
        sha256 = sha256,
        description = "Transcription multilingue locale avec whisper.cpp. Choisissez la variante adaptée à votre téléphone.",
        role = ModelRole.TRANSCRIPTION,
        format = "GGML · Whisper.cpp",
        source = WHISPER_REPO,
        badge = badge,
        repoId = WHISPER_REPO,
        recommendedRamBytes = (size * 2L).coerceAtLeast(1_073_741_824L),
    )

    private fun long(id: String, name: String, repo: String, fileName: String, size: Long, sha256: String, ram: Long) = AiModel(
        id = id, name = name, fileName = fileName, url = "https://huggingface.co/ggml-org/$repo/resolve/main/$fileName", sizeBytes = size, sha256 = sha256,
        description = "Très longue mémoire, jusqu’à 128 000 tokens : l’équivalent d’un livre. Lit aussi les photos, grâce à un module de vision de 560 Mo téléchargé avec lui.",
        role = ModelRole.CONVERSATION, format = "GGUF · GPU / CPU", source = "ggml-org/$repo", badge = "128K", repoId = "ggml-org/$repo",
        recommendedRamBytes = ram, experimental = true, vision = true,
    )
    /** Module de vision séparé de [model], s’il en a un. */
    fun eyesOf(model: AiModel): AiModel? = seed.firstOrNull { it.role == ModelRole.EYES && it.id == model.id + "-vue" }
    /** Petit modèle qui accélère l’écriture de [model], s’il en a un. */
    fun boostOf(model: AiModel): AiModel? = seed.firstOrNull { it.role == ModelRole.BOOST && it.id == model.id + "-elan" }
    /** Fichiers qui accompagnent [model] : vision et accélération. */
    fun helpersOf(model: AiModel): List<AiModel> = listOfNotNull(eyesOf(model), boostOf(model))
    private fun boost(owner: String, name: String, repo: String, fileName: String, size: Long, sha256: String) = AiModel(
        id = "$owner-elan", name = "$name · accélération", fileName = fileName, url = "https://huggingface.co/ggml-org/$repo/resolve/main/$fileName", sizeBytes = size, sha256 = sha256,
        description = "Devine les mots suivants pour que $name 128k écrive plus vite.", role = ModelRole.BOOST, format = "GGUF", recommendedRamBytes = 7_000_000_000L, source = "ggml-org/$repo", repoId = "ggml-org/$repo",
    )
    private fun eyes(owner: String, name: String, repo: String, fileName: String, size: Long, sha256: String) = AiModel(
        id = "$owner-vue", name = "$name · vision", fileName = fileName, url = "https://huggingface.co/ggml-org/$repo/resolve/main/$fileName", sizeBytes = size, sha256 = sha256,
        description = "Permet à $name 128k de lire les photos.", role = ModelRole.EYES, format = "GGUF", recommendedRamBytes = 7_000_000_000L, source = "ggml-org/$repo", repoId = "ggml-org/$repo",
    )

    private fun chat(
        id: String,
        name: String,
        repo: String,
        fileName: String,
        size: Long,
        sha256: String,
        badge: String? = null,
        experimental: Boolean = false,
        vision: Boolean = false,
        soc: String? = null,
        gated: Boolean = false,
    ) = AiModel(
        id = id,
        name = name,
        fileName = fileName,
        url = "https://huggingface.co/$LITERT_AUTHOR/$repo/resolve/main/$fileName",
        sizeBytes = size,
        sha256 = sha256,
        description = "Modèle de conversation LiteRT-LM à exécuter localement. Les variantes récentes peuvent demander beaucoup de mémoire.",
        role = ModelRole.CONVERSATION,
        format = if (soc == null) "LiteRT-LM · GPU / CPU" else "LiteRT-LM · NPU $soc",
        source = "$LITERT_AUTHOR/$repo",
        badge = badge,
        repoId = "$LITERT_AUTHOR/$repo",
        recommendedRamBytes = (size * 2L).coerceAtLeast(2_147_483_648L),
        experimental = experimental,
        vision = vision,
        soc = soc,
        gated = gated,
    )
}
