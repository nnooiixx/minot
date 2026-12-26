# Minot

> **Ton IA de poche. Tout reste sur ton téléphone.**

Minot est une application Android de carnet vocal intelligent et d’assistant IA local. Le nom évoque un petit compagnon, avec une référence au parler provençal et marseillais.

## État du projet

La version `0.3.0` est en cours de validation. Les builds Debug et Release, les tests Rust et les tests unitaires Android passent. Aucun test sur appareil physique n’est encore revendiqué.

### Implémenté

- Onboarding en trois étapes, fluide et facultatif, avec pack de démarrage ou accès direct au catalogue.
- Interface Kotlin/Jetpack Compose refondue avec une identité originale inspirée de Mistral : palette chaude, motifs pixel, cartes arrondies et thèmes clair/sombre.
- Enregistrement audio WAV PCM 16 bits, mono, 16 kHz.
- Stockage privé des notes avec Room, lecture, recherche et suppression.
- Recherche lexicale insensible aux accents et génération de titres dans le cœur Rust.
- Transcription locale avec whisper.cpp, configurée explicitement pour le CPU et la détection automatique de langue suivie de la transcription.
- Conversation locale avec LiteRT-LM et sélection du modèle de chat.
- Catalogue initial de 25 modèles Whisper et LiteRT-LM, avec synchronisation des métadonnées Hugging Face, cache local et découverte limitée aux fichiers compatibles.
- Téléchargement à la demande avec progression en octets, annulation, reprise des fichiers partiels, contrôle de l’espace disponible et vérification SHA-256 pendant le transfert puis au chargement du modèle.
- Sélection persistante d’un modèle de transcription et d’un modèle de conversation.
- Avertissements de taille et de RAM conseillée, confirmation pour les très gros fichiers et signalement des variantes expérimentales.
- Détection des releases GitHub au démarrage, toutes les six heures et manuellement, avec dialogue de mise à jour, téléchargement SHA-256 et confirmation d’installation Android.

### Pas encore implémenté

- Résumés automatiques et extraction de points d’action.
- Thèmes automatiques.
- Recherche sémantique par embeddings.
- Injection automatique des notes dans le contexte du chat.
- Tests instrumentés sur appareil physique ou émulateur.
- Validation de chaque variante communautaire sur tous les téléphones.

Ces éléments restent sur la feuille de route ; l’interface ne simule pas leur présence.

## Catalogue de modèles

Le catalogue embarqué contient des variantes Whisper Tiny à Large v3 et des assistants Gemma, Qwen, LFM, MiniCPM, SmolLM, DeepSeek et Phi. À l’ouverture de l’écran **Modèles**, Minot interroge l’API publique Hugging Face pour actualiser les tailles, les empreintes et les variantes compatibles. Le dernier catalogue est mis en cache ; en cas d’échec réseau, la liste locale reste utilisable.

Seuls les fichiers GGML Whisper et les paquetages LiteRT-LM CPU génériques sont proposés automatiquement. Les variantes NPU/GPU constructeur, vision, audio et embeddings sont exclues. Les modèles récents ou communautaires sont marqués **expérimentaux** : leur présence dans le catalogue ne signifie pas qu’ils ont été validés sur tous les appareils.

Les modèles ne sont jamais téléchargés sans action de l’utilisateur. Le réseau sert aux métadonnées du catalogue et aux téléchargements choisis ; les enregistrements, transcriptions et conversations sont ensuite traités sur l’appareil.

## Architecture

| Couche | Technologie |
|---|---|
| UI | Kotlin 2.5.0, Jetpack Compose BOM 2026.12.00, Material 3 |
| Build | AGP 9.5.3, Gradle 9.6.0, JDK 17, KSP 2.3.16 |
| Données | Room 2.8.5 |
| Cœur métier | Rust, `jni` 0.22.5, `cargo-ndk` 4.1.2 |
| Transcription | whisper.cpp 1.9.6 via JNI/CMake, CPU explicite |
| LLM local | LiteRT-LM Android 0.21.0 |
| Catalogue | API publique Hugging Face, cache SharedPreferences |
| Mises à jour | GitHub Releases API, comparateur sémantique, FileProvider |
| Concurrence | Coroutines 1.11.0 et Flow |

Le projet utilise le support Kotlin intégré à AGP 9, et non l’ancien plugin `kotlin-android`.

```text
app/                         Application Android, Compose et bridge Whisper
├── data/                    Room, entités, DAO et repository
├── audio/                   Enregistrement WAV et lecture
├── ai/                      Catalogue, modèles, téléchargement et transcription
├── core/                    Contrat JNI du cœur Rust
├── ui/                      Onboarding, écrans, ViewModels et thème
└── cpp/                     Bridge JNI et configuration whisper.cpp
core-rust/                   Normalisation, titres, scoring et tests Rust
docs/                        Choix techniques et architecture détaillée
```

Voir [ARCHITECTURE.md](docs/ARCHITECTURE.md), [MODELS.md](docs/MODELS.md), [UPDATES.md](docs/UPDATES.md) et [TECH_STACK.md](docs/TECH_STACK.md) pour les décisions et les sources.

## Prérequis

- JDK 17.
- Android SDK Platform 37.2 et Build Tools 36.0.0.
- NDK 28.2.13676358 et CMake 3.31.6.
- Rust avec les cibles :

```bash
rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk --locked
```

Configurer le SDK dans `local.properties` ou avec `ANDROID_HOME` :

```properties
sdk.dir=/chemin/vers/Android/Sdk
```

## Compiler l’APK

```bash
export JAVA_HOME=/chemin/vers/jdk-17
export ANDROID_HOME=/chemin/vers/Android/Sdk
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.2.13676358"

./gradlew :app:assembleDebug
```

L’APK Debug signée pour test est produite dans :

```text
app/build/outputs/apk/debug/app-debug.apk
```

Installation sur un appareil 64 bits connecté :

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Pour vérifier également l’optimisation R8 :

```bash
./gradlew :app:assembleRelease
```

La Release produite localement n’est **pas signée pour distribution**. Une configuration de signature et une validation sur appareils sont nécessaires avant publication.

## Utiliser Minot

1. Au premier lancement, parcourir l’onboarding ou toucher **Passer**.
2. Dans **Modèles**, laisser la synchronisation Hugging Face se terminer ou utiliser le catalogue local.
3. Choisir une variante, vérifier sa taille et sa RAM conseillée, puis toucher **Télécharger**.
4. Une fois le fichier présent, toucher **Utiliser ce modèle** pour le rendre actif.
5. Dans **Notes**, autoriser le micro au moment de la première note, enregistrer puis choisir **Transcrire**.
6. Dans **Assistant**, démarrer le modèle de conversation sélectionné puis envoyer un message.
7. Utiliser **Décharger** avant de supprimer un modèle de conversation actuellement chargé.
8. Toucher le numéro de version dans **Notes** pour rechercher une mise à jour. Si une release compatible est détectée, choisir **Mettre à jour** ou **Plus tard**.

L’application cible uniquement les ABI 64 bits `arm64-v8a` et `x86_64`, avec `minSdk 24`.

## Vérifications

```bash
cargo test --manifest-path core-rust/Cargo.toml
cargo clippy --manifest-path core-rust/Cargo.toml --all-targets -- -D warnings

./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

Sur une machine avec peu de mémoire, limiter les workers :

```bash
export CMAKE_BUILD_PARALLEL_LEVEL=2
./gradlew :app:assembleRelease --max-workers=1
```

## Confidentialité

- Notes, audios, catalogue en cache et modèles restent dans le stockage privé de l’application.
- Les règles de sauvegarde cloud et de transfert excluent les données.
- Le trafic cleartext est désactivé.
- Aucun compte, service de transcription ou API de chat n’est configuré.
- La suppression d’une note supprime aussi son WAV dans le dossier privé prévu.

## Licence et distribution

Aucune licence de projet ni configuration de publication n’a encore été choisie. Les modèles et bibliothèques tierces conservent leurs licences respectives.
