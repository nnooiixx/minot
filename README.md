# Minot 0.8 • Assistant Android local

Minot discute par écrit ou à voix haute, comprend des photos et des documents, et se souvient de ce que tu lui demandes. Les modèles s’exécutent sur le téléphone. Internet sert au téléchargement des modèles, aux mises à jour et aux recherches que tu autorises.

## Installer sur Android

Télécharge l’APK de la [dernière version stable disponible sur GitHub](https://github.com/nnooiixx/minot/releases). Les fichiers portant la mention « test » s’installent séparément. Les mises à jour du canal stable nécessitent une confirmation dans Minot puis dans Android.

## Découvrir l’application

1. **Choisir un modèle** — Ouvre **Modèles → Chat**. L’onglet **Vision** regroupe les modèles qui voient les images. Pour la voix, installe aussi un modèle dans **Dictée**.
2. **Parler** — Le bouton vert lance une conversation mains libres. Parle, fais une pause, et Minot répond. Parle ou touche la mascotte pour l’interrompre. Le petit micro sert à dicter un message à relire.
3. **Joindre** — Le bouton **+** ouvre l’appareil photo, les images et les documents. Le partage Android fonctionne aussi.
4. **Retenir** — Écris « Retiens que je suis végétarien ». Tout se consulte et s’efface dans **Mémoire**. Une **discussion privée** disparaît dès que tu la quittes.
5. **Agir** — « Mets un minuteur de 10 minutes », « Rappelle-moi demain à 9 h d’appeler Paul », « 15 % de 240 ». Minot demande ton accord avant d’agir et n’envoie jamais un message à ta place.
6. **Consulter tes documents** — Ajoute-les dans **Menu → Documents**, puis active **Docs** dans le chat. Un modèle facultatif permet de chercher par le sens.
7. **Sauvegarder** — **Mémoire → Données → Créer une sauvegarde** produit un fichier chiffré à restaurer sur un autre téléphone.
8. **Remplacer Gemini** — **Réglages → Voix → Assistant du téléphone** ouvre Minot avec le bouton latéral.
9. **Accélérer** — **Réglages → Performances → Lancer le test** compare les moteurs sur ton téléphone et retient le plus rapide.

## Consulter le Web

- Quand une question semble demander une information récente, Minot propose une recherche. Dans **Réglages**, choisis **Jamais**, **Demander** ou **Automatique**. Le bouton **Web** force une recherche pour un message.
- Seuls les mots de recherche sont envoyés, puis Minot ouvre les pages trouvées. Les sites contactés voient ton adresse IP. Tu peux aussi donner un à trois liens HTTPS publics, y compris vers des PDF.
- Les moteurs se relaient si l’un refuse. Une clé [Brave Search](https://brave.com/search/api/) personnelle est facultative. Si tout échoue, cherche dans le navigateur puis choisis **Partager → Minot**.
- Touche une source ou une citation pour vérifier l’extrait. Un modèle peut se tromper, même avec des sources.

## Développement

Le projet demande JDK 17, Android SDK 37.2, Build Tools 36.0.0, NDK 28.2.13676358 et CMake 3.31.6. Configure `ANDROID_HOME` ou `sdk.dir` dans `local.properties`. Le premier build télécharge les dépendances Gradle et les sources de whisper.cpp.

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Android 7.0 minimum, bibliothèques natives ARM64 et x86_64. Le mode Debug est dédié aux essais. Une distribution stable nécessite une clé de signature gérée par le propriétaire du projet. Les tests parcourent l’application avec un modèle simulé et écrivent des captures dans `app/build/screens`. Le GPU, le NPU, le micro, la caméra et les voix se vérifient sur un téléphone.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Composants et versions](docs/TECH_STACK.md)
- [Modèles et téléchargements](docs/MODELS.md)
- [Distribution et mises à jour](docs/UPDATES.md)
