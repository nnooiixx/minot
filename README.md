# Minot

> **Ton IA de poche. Tout reste sur ton téléphone.**

Minot est une application Android de carnet vocal intelligent et d’assistant IA local. Le nom évoque un petit compagnon, avec une référence au parler provençal et marseillais.

## État du projet

La version `0.1.0` est un **MVP fonctionnel en cours de validation**. Les builds Debug et Release, les tests Rust et les tests unitaires Android passent. Aucun test sur appareil physique n’est encore revendiqué.

### Implémenté dans ce MVP

- Enregistrement audio WAV PCM 16 bits, mono, 16 kHz.
- Stockage privé des notes avec Room.
- Lecture et suppression des enregistrements.
- Recherche lexicale insensible aux accents, calculée par le cœur Rust.
- Génération de titres en Rust après transcription.
- Transcription locale à la demande avec whisper.cpp et Whisper Tiny.
- Conversation locale avec LiteRT-LM et Qwen3 0.6B.
- Téléchargement explicite des modèles avec vérification SHA-256.
- Chargement et déchargement contrôlé du modèle de conversation.
- Interface Kotlin/Jetpack Compose avec thème clair et sombre.

### Pas encore implémenté

- Résumés automatiques et extraction de points d’action.
- Thèmes automatiques.
- Recherche sémantique par embeddings.
- Injection automatique des notes dans le contexte du chat.
- Tests instrumentés sur appareil physique ou émulateur.

Ces éléments restent sur la feuille de route ; l’interface ne simule pas leur présence.

## Architecture

| Couche | Technologie |
|---|---|
| UI | Kotlin 2.5.0, Jetpack Compose BOM 2026.12.00, Material 3 |
| Build | AGP 9.5.3, Gradle 9.6.0, JDK 17, KSP 2.3.16 |
| Données | Room 2.8.5 |
| Cœur métier | Rust, `jni` 0.22.5, `cargo-ndk` 4.1.2 |
| Transcription | whisper.cpp 1.9.6 via JNI/CMake |
| LLM local | LiteRT-LM Android 0.21.0 |
| Concurrence | Coroutines 1.11.0 et Flow |

Le projet utilise le support Kotlin intégré à AGP 9, et non l’ancien plugin `kotlin-android`.

```text
app/                         Application Android, Compose et bridge Whisper
├── data/                    Room, entités, DAO et repository
├── audio/                   Enregistrement WAV et lecture
├── ai/                      Modèles, téléchargement et transcription
├── core/                    Contrat JNI du cœur Rust
├── ui/                      Écrans et ViewModels
└── cpp/                     Bridge JNI et configuration whisper.cpp
core-rust/                   Normalisation, titres, scoring et tests Rust
docs/                        Choix techniques et architecture détaillée
```

Voir [ARCHITECTURE.md](docs/ARCHITECTURE.md) et [TECH_STACK.md](docs/TECH_STACK.md) pour les décisions, les sources officielles et les alternatives écartées.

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

1. Ouvrir l’onglet **Modèles**.
2. Télécharger **Whisper Tiny** — environ 74 Mio — pour la transcription.
3. Télécharger **Qwen3 0.6B** — environ 585 Mio — pour le chat local.
4. Dans **Notes**, autoriser le micro puis enregistrer une note.
5. Ouvrir la note et choisir **Transcrire**.
6. Dans **Assistant**, charger le modèle puis envoyer un message.
7. Choisir **Décharger le modèle** avant de supprimer le fichier LLM.

Le réseau sert uniquement au téléchargement explicite des modèles. Les enregistrements, transcriptions et conversations sont ensuite traités sur l’appareil. Les modèles ne sont pas inclus dans l’APK.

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

- Notes, audios et modèles restent dans le stockage privé de l’application.
- Les règles de sauvegarde cloud et de transfert excluent les données.
- Le trafic cleartext est désactivé.
- Aucun compte, service de transcription ou API de chat n’est configuré.
- La suppression d’une note supprime aussi son WAV dans le dossier privé prévu.

## Licence et distribution

Aucune licence de projet ni configuration de publication n’a encore été choisie. Les modèles et bibliothèques tierces conservent leurs licences respectives.
