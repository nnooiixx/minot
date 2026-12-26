# Minot 0.5 • Assistant Android local

Minot permet de discuter par écrit ou de dicter un message sur Android. Après installation des modèles, l’inférence et la transcription s’exécutent sur le téléphone. La première ouverture propose Qwen3 0.6B. Le bouton **Passer** permet d’explorer l’application sans télécharger de modèle.

## Installer sur Android

Télécharge l’APK de la [dernière version stable disponible sur GitHub](https://github.com/nnooiixx/minot/releases). Les fichiers portant la mention « test » s’installent séparément. Les mises à jour du canal stable nécessitent une confirmation dans Minot puis dans Android.

## Découvrir l’application

1. Dans **Modèles → Chat**, ouvre la fiche d’un modèle et télécharge-le. Si tu as choisi une autre fiche que le modèle actif, touche **Discuter avec ce modèle** après le téléchargement.
2. Saisis une demande ou sélectionne un raccourci. Le moteur se charge au premier envoi. La réponse apparaît progressivement et tu peux l’arrêter.
3. Pour dicter, installe au préalable un modèle dans **Modèles → Dictée**. Le micro enregistre jusqu’à 90 secondes. Valide pour transcrire, puis relis et envoie le texte. Le fichier WAV temporaire est supprimé à la fin de la dictée.
4. Le menu donne accès aux discussions de la session, aux téléchargements, aux thèmes et à la vérification des mises à jour.

Le carnet de notes a été retiré. Aucun ancien fichier utilisateur n’est supprimé par une migration. L’APK de test possède un identifiant distinct et ne lit donc pas les données des installations précédentes. Les échanges ne sont pas sauvegardés entre deux processus Android. Copie les messages à conserver avant de quitter.

## Consulter le Web sans clé API

- Active **Web** pour un seul envoi. Saisis une recherche courte (280 caractères maximum) ou donne un à trois liens HTTPS publics. L’indication au-dessus du brouillon montre où partira la requête.
- Avec des liens, Minot les ouvre directement. Avec une recherche, seul le message en cours est envoyé à la page HTML de DuckDuckGo. Minot tente ensuite de lire trois résultats au maximum. Évite les données privées et les liens confidentiels. Les sites contactés voient l’adresse IP du téléphone ou du réseau.
- Touche une source pour vérifier l’extrait et ouvrir la page. Les sources restent accessibles sans modèle installé. Un modèle de chat est nécessaire pour rédiger une réponse et peut se tromper sur les faits et les références.
- Les pages demandant une connexion, du JavaScript ou une vérification humaine peuvent être illisibles. Si la recherche est bloquée, choisis **Chercher dans le navigateur** puis **Partager → Minot** sur la page qui t’intéresse. Relis le brouillon et appuie sur **Envoyer**.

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
