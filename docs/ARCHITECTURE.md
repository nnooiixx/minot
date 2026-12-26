# Architecture de Minot

## Vue d’ensemble

```text
Onboarding Compose ─── ModelsViewModel ─── ModelManager ─── sélection persistante
                              │
                              ├── ModelCatalogRepository ─── API Hugging Face
                              │             │
                              │             └── cache SharedPreferences + catalogue local
                              │
                              └── ModelDownloader ─── fichiers partiels + SHA-256

NotesViewModel ─── NoteRepository ─── Room ─── notes locales
      │
      ├── WavRecorder ─── WAV PCM 16 kHz mono
      ├── WhisperNative ─── whisper.cpp CPU ─── modèle GGML sélectionné
      └── MinotCore ─── JNI ─── cœur Rust

ChatViewModel ─── LiteRT-LM ─── modèle .litertlm sélectionné
```

## Modules

```text
app/                         Application Android et interfaces Compose
├── data/                    Entités, DAO, base Room et repository
├── audio/                   Enregistrement WAV et lecture audio
├── ai/                      Catalogue, sélection, téléchargement et inférence
├── update/                  Releases GitHub, versions et installation Android
├── core/                    Accès Kotlin aux fonctions Rust
├── ui/                      Onboarding, écrans, ViewModels et thème
└── cpp/                     Bridge JNI et build whisper.cpp
core-rust/                   Logique métier portable et tests Rust
docs/                        Décisions techniques et architecture
```

## Flux d’une note

1. L’utilisateur autorise le micro au moment de la première note et lance l’enregistrement.
2. `WavRecorder` écrit du PCM 16 bits, mono, 16 kHz, avec un en-tête WAV.
3. À l’arrêt, les métadonnées sont insérées dans Room.
4. La recherche normalise la requête et calcule les scores dans Rust.
5. Si le modèle Whisper sélectionné est présent, la transcription s’exécute sur un dispatcher IO.
6. Le bridge Whisper utilise explicitement le CPU, désactive le chemin GPU/flash attention et détecte la langue sans interrompre la transcription.
7. Le texte et le titre produit par Rust sont enregistrés dans Room.

## Flux du catalogue et des téléchargements

1. `ModelCatalogRepository` charge le catalogue local ou son cache.
2. À l’ouverture de l’écran Modèles, il interroge les API publiques Hugging Face avec un maximum de quatre requêtes concurrentes.
3. Les fichiers compatibles sont fusionnés avec le catalogue de secours ; les échecs réseau conservent les entrées existantes.
4. `ModelsViewModel` expose les états de téléchargement et la sélection persistante par rôle.
5. `ModelDownloader` écrit un fichier `.part`, accepte une reprise HTTP Range, calcule le SHA-256 et ne déplace le fichier final qu’après validation.
6. L’annulation conserve le fichier partiel ; une erreur de taille ou d’empreinte le supprime.

## Flux du chat local

1. L’utilisateur télécharge et sélectionne un modèle `.litertlm` depuis le catalogue ou directement depuis l’Assistant.
2. `ChatViewModel` initialise `Engine` sur un executor mono-thread avec le backend CPU.
3. Une `Conversation` conserve le contexte de la discussion.
4. Les messages sont envoyés sans API réseau.
5. La conversation puis le moteur sont fermés une seule fois, dans le bon ordre.

## Flux de mise à jour

1. `AppUpdateViewModel` consulte `releases/latest` au démarrage, toutes les six heures et à la demande.
2. `VersionComparator` compare le tag GitHub à `BuildConfig.VERSION_NAME`.
3. Une version plus récente ouvre un dialogue ; le report est mémorisé par tag.
4. Seule la release contenant `minot-app.apk` et son digest SHA-256 est installée automatiquement.
5. `ModelDownloader` vérifie le fichier, puis `AppUpdateInstaller` utilise un `FileProvider` limité à `cacheDir/updates`.
6. Android affiche sa propre confirmation avant l’installation ; aucune installation silencieuse n’est tentée.

## Confidentialité

- Les enregistrements, la base Room, le cache du catalogue et les modèles sont dans le stockage privé de l’application.
- Les règles de sauvegarde cloud et de transfert excluent les données de l’application.
- Le trafic cleartext est désactivé.
- Le réseau sert aux métadonnées publiques du catalogue et aux téléchargements explicites des modèles.
- Aucun service de transcription, de résumé ou de chat distant n’est configuré.

## Limites actuelles

- Les résumés automatiques et l’extraction de points d’action ne sont pas encore câblés.
- Les thèmes automatiques et la recherche sémantique par embeddings ne sont pas encore implémentés.
- La recherche actuelle est lexicale, accent-insensible, et calculée par le cœur Rust.
- Le chat ne reçoit pas encore automatiquement le contenu des notes comme contexte.
- Les variantes communautaires récentes ne sont pas validées sur tous les appareils.
- Aucun test sur appareil physique n’est revendiqué sans appareil connecté.
