# Architecture de Minot

## Vue d’ensemble

```text
Compose UI
   │
   ├── NotesViewModel ─── NoteRepository ─── Room ─── notes locales
   │         │
   │         ├── WavRecorder ─── WAV PCM 16 kHz mono
   │         ├── WhisperNative ─── whisper.cpp ─── modèle local
   │         └── MinotCore ─── JNI ─── cœur Rust
   │
   ├── ChatViewModel ─── LiteRT-LM ─── modèle .litertlm local
   │
   └── ModelsViewModel ─── ModelDownloader ─── fichiers modèles vérifiés
```

## Modules

```text
app/                         Application Android et interfaces Compose
├── data/                    Entités, DAO, base Room et repository
├── audio/                   Enregistrement WAV et lecture audio
├── ai/                      Transcription, LLM et téléchargement des modèles
├── core/                    Accès Kotlin aux fonctions Rust
├── ui/                      Écrans, ViewModels et thème
└── cpp/                     Bridge JNI et build whisper.cpp
core-rust/                   Logique métier portable et tests Rust
docs/                        Décisions techniques et architecture
```

## Flux d’une note

1. L’utilisateur autorise le micro et lance l’enregistrement.
2. `WavRecorder` écrit du PCM 16 bits, mono, 16 kHz, avec un en-tête WAV.
3. À l’arrêt, les métadonnées sont insérées dans Room.
4. La recherche normalise la requête et calcule les scores dans Rust.
5. Si le modèle Whisper est présent, la transcription s’exécute sur un dispatcher IO.
6. Le texte et le titre produit par Rust sont enregistrés dans Room.

## Flux du chat local

1. L’utilisateur télécharge le modèle `.litertlm` depuis l’écran Modèles.
2. `ChatViewModel` initialise `Engine` sur un executor mono-thread.
3. Une `Conversation` conserve le contexte de la discussion.
4. Les messages sont envoyés sans API réseau.
5. La conversation puis le moteur sont fermés une seule fois, dans le bon ordre.

## Confidentialité

- Les enregistrements, la base Room et les modèles sont dans le stockage privé de l’application.
- Les règles de sauvegarde cloud et de transfert excluent les données de l’application.
- Le trafic cleartext est désactivé.
- Le réseau sert uniquement au téléchargement explicite des modèles.
- Aucun service de transcription, de résumé ou de chat distant n’est configuré.

## Limites du MVP

- Les résumés automatiques et l’extraction de points d’action ne sont pas encore câblés.
- Les thèmes automatiques et la recherche sémantique par embeddings ne sont pas encore implémentés.
- La recherche actuelle est lexicale, accent-insensible, et calculée par le cœur Rust.
- Le chat ne reçoit pas encore automatiquement le contenu des notes comme contexte.
- Aucun test sur appareil physique n’est revendiqué sans appareil connecté.
