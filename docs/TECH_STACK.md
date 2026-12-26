# Choix techniques

Décision initiale arrêtée le 26 décembre 2026 après consultation des documentations officielles et des métadonnées Maven. Le catalogue et l’interface ont été étendus le même jour.

## Architecture retenue

| Couche | Technologie | Raison |
|---|---|---|
| Interface Android | Kotlin 2.5.0, Jetpack Compose BOM 2026.12.00, Material 3 | Compose est le toolkit UI natif recommandé par Google |
| Build | AGP 9.5.3, Gradle 9.6.0, JDK 17 | Versions stables compatibles ; AGP 9.5 demande Gradle 9.6 au minimum |
| Données locales | Room 2.8.5 avec KSP 2.3.16 | Requêtes typées, Flow et traitement des annotations Kotlin-first |
| Cœur métier | Rust, crate `jni` 0.22.5, `cargo-ndk` 4.1.2 | Code métier partagé, mémoire maîtrisée et tests natifs |
| Transcription | whisper.cpp 1.9.6 via JNI/CMake | Inférence Whisper locale sur fichiers WAV, sans service cloud |
| Conversation LLM | LiteRT-LM Android 0.21.0 | Version release actuelle sur Google Maven au 26 décembre 2026 |
| Catalogue | API publique Hugging Face et `org.json` | Métadonnées récentes sans compte ni nouveau SDK |
| Mises à jour | GitHub Releases API, `BuildConfig`, FileProvider | Détection sémantique et installation confirmée par Android |
| Concurrence | Coroutines 1.11.0 et Flow | Intégration native à Compose, Room et LiteRT-LM |

## Pourquoi du Rust, mais pas du Rust partout

Rust est utilisé pour la normalisation Unicode, la génération de titres et le scoring de recherche. Cette surface est indépendante d’Android et testée avec `cargo test`.

L’interface reste en Kotlin pour bénéficier directement des API Android et de Compose. JNI est retenu pour le MVP afin de garder une petite surface native explicite. UniFFI reste une évolution pertinente lorsque le cœur partagé et les bindings multiplateformes deviendront plus grands.

whisper.cpp et LiteRT-LM sont des moteurs natifs spécialisés. Les réécrire en Rust ajouterait du risque sans bénéfice produit immédiat.

## IA embarquée

- **LiteRT-LM** est préféré à l’ancienne API MediaPipe LLM Inference pour les nouveaux développements. La version 0.21.0 expose `Engine`, `Conversation` et `sendMessageStream`.
- **whisper.cpp** est préféré à `SpeechRecognizer` pour transcrire un fichier enregistré : le traitement ne dépend pas d’un service de reconnaissance potentiellement distant.
- **ONNX Runtime Mobile** reste une alternative, mais impose davantage de conversion de modèles pour ce MVP.
- Les modèles ne sont pas intégrés à l’APK. Ils sont téléchargés uniquement à la demande, puis exécutés localement.
- Seules les ABI 64 bits `arm64-v8a` et `x86_64` sont packagées. L’AAR LiteRT-LM 0.21.0 inspecté ne fournit que ces deux ABI.
- Le bridge Whisper force `use_gpu = false` et `flash_attn = false`, car le build Minot est CPU-only. `detect_language` reste désactivé pendant `whisper_full` : la valeur `auto` détecte la langue puis poursuit la transcription au lieu de retourner immédiatement.

## Catalogue et intégrité

Le catalogue initial est dans `MinotModelCatalog.kt`. Il contient 25 entrées et des empreintes SHA-256 relevées sur l’API Hugging Face. `ModelCatalogRepository` actualise les métadonnées et découvre uniquement les fichiers compatibles, avec un maximum de 24 dépôts LiteRT et quatre requêtes concurrentes.

Les variantes NPU/GPU constructeur, vision, audio et embeddings sont exclues. Les nouveautés communautaires sont marquées expérimentales. Les tailles et la RAM affichée sont des indications, pas une validation matérielle.

Le téléchargeur calcule le SHA-256 pendant le transfert, prend en charge les reprises HTTP Range et supprime le fichier partiel en cas d’erreur de validation. L’annulation volontaire conserve le fichier partiel pour une reprise ultérieure.

## Compatibilité native

- `minSdk 24`, requis par LiteRT-LM.
- `compileSdk 37.2` et `targetSdk 37`.
- Build Tools 36.0.0 et NDK 28.2.13676358.
- Alignement des bibliothèques natives sur des pages de 16 Kio.
- Initialisation du LLM hors du thread principal et cycle de vie sur un executor mono-thread.

## Interface

Le thème utilise une palette originale inspirée des couleurs publiques de Mistral — jaune, orange et rouge — avec un motif pixel Minot dessiné dans Compose. Aucun asset de marque Mistral n’est embarqué. L’onboarding utilise `HorizontalPager`, les permissions sont contextuelles et le catalogue reste accessible sans téléchargement obligatoire.

## Sources

- [Jetpack Compose](https://developer.android.com/compose)
- [AGP 9.5 — compatibilité](https://developer.android.com/build/releases/agp-9-5-0-release-notes)
- [Migration vers KSP](https://developer.android.com/build/migrate-to-ksp)
- [UniFFI avec Gradle](https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html)
- [cargo-ndk](https://github.com/bbqsrc/cargo-ndk)
- [whisper.cpp Android](https://github.com/ggml-org/whisper.cpp/tree/master/examples/whisper.android)
- [Whisper.cpp — modèles](https://github.com/ggml-org/whisper.cpp/blob/master/models/README.md)
- [LiteRT-LM Android](https://developers.google.com/edge/litert-lm/android)
- [Guide LiteRT-LM 0.21.0](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.21.0/docs/api/kotlin/getting_started.md)
- [Hugging Face — API](https://huggingface.co/docs/hub/api)
- [Mistral — brand assets](https://mistral.ai/brand/)
- [GitHub — Releases et assets](https://docs.github.com/en/rest/releases)
- [Android — FileProvider](https://developer.android.com/training/secure-file-sharing/setup-sharing)
- [ONNX Runtime Mobile](https://onnxruntime.ai/docs/tutorials/mobile/)
