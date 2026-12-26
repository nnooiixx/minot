# Choix techniques

Décision arrêtée le 26 décembre 2026 après consultation des documentations officielles et des métadonnées Maven.

## Architecture retenue

| Couche | Technologie | Raison |
|---|---|---|
| Interface Android | Kotlin 2.5.0, Jetpack Compose BOM 2026.12.00, Material 3 | Compose est le toolkit UI natif recommandé par Google |
| Build | AGP 9.5.3, Gradle 9.6.0, JDK 17 | Versions stables compatibles ; AGP 9.5 demande Gradle 9.6 au minimum |
| Données locales | Room 2.8.5 avec KSP 2.3.16 | Requêtes typées, Flow et traitement des annotations Kotlin-first |
| Cœur métier | Rust, crate `jni` 0.22.5, `cargo-ndk` 4.1.2 | Code métier partagé, mémoire maîtrisée et tests natifs |
| Transcription | whisper.cpp 1.9.6 via JNI/CMake | Inférence Whisper locale sur fichiers WAV, sans service cloud |
| Conversation LLM | LiteRT-LM Android 0.21.0 | API Kotlin officielle pour modèles `.litertlm`, CPU/GPU/NPU |
| Concurrence | Coroutines 1.11.0 et Flow | Intégration native à Compose, Room et LiteRT-LM |

## Pourquoi du Rust, mais pas du Rust partout

Rust est utilisé pour la normalisation Unicode, la génération de titres et le scoring de recherche. Cette surface est indépendante d’Android et testé avec `cargo test`.

L’interface reste en Kotlin pour bénéficier directement des API Android et de Compose. JNI est retenu pour le MVP afin de garder une petite surface native explicite. UniFFI reste une évolution pertinente lorsque le cœur partagé et les bindings multiplateformes deviendront plus grands.

whisper.cpp et LiteRT-LM sont des moteurs natifs spécialisés. Les réécrire en Rust ajouterait du risque sans bénéfice produit immédiat.

## IA embarquée

- **LiteRT-LM** est préféré à l’ancienne API MediaPipe LLM Inference pour les nouveaux développements. La version 0.21.0 expose `Engine`, `Conversation` et `sendMessageStream`.
- **whisper.cpp** est préféré à `SpeechRecognizer` pour transcrire un fichier enregistré : le traitement ne dépend pas d’un service de reconnaissance potentiellement distant.
- **ONNX Runtime Mobile** reste une alternative, mais impose davantage de conversion de modèles pour ce MVP.
- Les modèles ne sont pas intégrés à l’APK. Ils sont téléchargés uniquement à la demande, puis exécutés localement.
- Seules les ABI 64 bits `arm64-v8a` et `x86_64` sont packagées. L’AAR LiteRT-LM 0.21.0 inspecté ne fournit que ces deux ABI.

## Modèle et intégrité

| Modèle | Taille | SHA-256 attendu |
|---|---:|---|
| `ggml-tiny.bin` | 77 691 713 octets | `be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21` |
| `Qwen3-0.6B.litertlm` | 613 722 264 octets | `c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108` |

Les empreintes correspondent aux champs `lfs.sha256` de l’API Hugging Face. Celle de Whisper a aussi été recalculée après téléchargement. Le téléchargeur calcule le SHA-256 pendant le transfert et supprime le fichier partiel en cas d’échec.

## Compatibilité native

- `minSdk 24`, requis par LiteRT-LM.
- `compileSdk 37.2` et `targetSdk 37`.
- Build Tools 36.0.0 et NDK 28.2.13676358.
- Alignement des bibliothèques natives sur des pages de 16 Kio.
- Initialisation du LLM hors du thread principal et cycle de vie sur un executor mono-thread.

## Sources

- [Jetpack Compose](https://developer.android.com/compose)
- [AGP 9.5 — compatibilité](https://developer.android.com/build/releases/agp-9-5-0-release-notes)
- [Migration vers KSP](https://developer.android.com/build/migrate-to-ksp)
- [UniFFI avec Gradle](https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html)
- [cargo-ndk](https://github.com/bbqsrc/cargo-ndk)
- [whisper.cpp Android](https://github.com/ggml-org/whisper.cpp/tree/master/examples/whisper.android)
- [LiteRT-LM Android](https://developers.google.com/edge/litert-lm/android)
- [Guide LiteRT-LM 0.21.0](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.21.0/docs/api/kotlin/getting_started.md)
- [Bonnes pratiques Android pour LiteRT-LM](https://developer.android.com/agents/skills/device-ai/litert/litert-lm/skill)
- [ONNX Runtime Mobile](https://onnxruntime.ai/docs/tutorials/mobile/)
