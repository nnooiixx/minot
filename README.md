# Minot 0.4 • Assistant Android local

Minot permet de discuter par écrit ou de dicter un message sur Android. Après installation des modèles, l’inférence et la transcription s’exécutent sur le téléphone. La première ouverture propose Qwen3 0.6B. Le bouton **Passer** permet d’explorer l’application sans télécharger de modèle.

## Découvrir l’application

1. Dans **Modèles → Chat**, ouvre la fiche d’un modèle et télécharge-le. Si tu as choisi une autre fiche que le modèle actif, touche **Discuter avec ce modèle** après le téléchargement.
2. Saisis une demande ou sélectionne un raccourci. Le moteur se charge au premier envoi. La réponse apparaît progressivement et tu peux l’arrêter.
3. Pour dicter, installe au préalable un modèle dans **Modèles → Dictée**. Le micro enregistre jusqu’à 90 secondes. Valide pour transcrire, puis relis et envoie le texte. Le fichier WAV temporaire est supprimé à la fin de la dictée.
4. Le menu donne accès aux discussions de la session, aux téléchargements, aux thèmes et à la vérification des mises à jour.

Le carnet de notes a été retiré. Aucun ancien fichier utilisateur n’est supprimé par une migration. L’APK de test possède un identifiant distinct et ne lit donc pas les données des installations précédentes. Les échanges ne sont pas sauvegardés entre deux processus Android. Copie les messages à conserver avant de quitter.

## Développement

Le projet demande JDK 17, Android SDK 37.2, Build Tools 36.0.0, NDK 28.2.13676358 et CMake 3.31.6. Configure `ANDROID_HOME` ou `sdk.dir` dans `local.properties`. Le premier build télécharge les dépendances Gradle et les sources de whisper.cpp.

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Android 7.0 minimum, bibliothèques natives ARM64 et x86_64. Le mode Debug est dédié aux essais. Une distribution stable nécessite une clé de signature gérée par le propriétaire du projet.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Composants et versions](docs/TECH_STACK.md)
- [Modèles et téléchargements](docs/MODELS.md)
- [Distribution et mises à jour](docs/UPDATES.md)
