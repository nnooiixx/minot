# Mises à jour de Minot

## Comportement dans l’application

Minot interroge `GET /repos/nnooiixx/minot/releases/latest` :

- au démarrage ;
- toutes les six heures tant que le processus est actif ;
- lorsqu’on choisit **Vérifier les mises à jour** dans les réglages.

Les tags doivent suivre la forme `vX.Y.Z`, par exemple `v0.4.0`. La comparaison est numérique : `v0.10.0` est correctement considéré comme plus récent que `v0.9.9`.

Si une version plus récente est détectée, une boîte de dialogue présente son tag, ses notes et son APK. **Plus tard** mémorise le tag ignoré ; une version différente déclenchera une nouvelle demande. Une vérification manuelle permet de revoir la même version.

## Contrat d’une release compatible

Pour permettre le téléchargement dans Minot, une release doit contenir :

1. Un tag sémantique `vX.Y.Z` plus récent que la version installée.
2. Une release stable publiée : l’endpoint `releases/latest` ignore les drafts et prereleases.
3. Un APK universel 64 bits signé, nommé exactement **`minot-app.apk`**, contenant `arm64-v8a` et `x86_64`.
4. Le champ **`digest` SHA-256** de l’asset, fourni par l’API GitHub.
5. Des notes de version dans le champ `body` de la release.

Si plusieurs APK sont présents sans asset nommé `minot-app.apk`, Minot n’en choisit aucun au hasard et ouvre la page GitHub. Si le digest est absent, l’installation automatique est également désactivée et la page GitHub est ouverte.

## Installation et sécurité

- L’utilisateur confirme d’abord dans Minot.
- Android peut demander l’autorisation **Installer des applications inconnues** pour Minot.
- L’APK est téléchargé dans `cacheDir/updates`, dans le stockage privé.
- Le téléchargeur vérifie la taille et le SHA-256, y compris pour un fichier déjà présent.
- Un `FileProvider` limité au sous-dossier `updates/` transmet l’APK au système.
- **Android affiche sa propre confirmation avant l’installation. Minot ne peut pas installer silencieusement.**

L’APK de mise à jour doit être signé avec la même clé que l’application installée. Une APK signée avec une autre clé sera refusée par Android ; dans ce cas, conserve les données importantes avant toute réinstallation. La version de test 0.5 utilise son propre identifiant Android et s’installe à côté de la version stable et du test 0.4. Elle ne partage ni les données ni les modèles de ces installations.

## Limites et confidentialité

- L’API publique GitHub est appelée sans jeton et peut appliquer des limites de débit. Les erreurs automatiques restent discrètes ; une vérification manuelle affiche le problème.
- Seules des requêtes HTTPS vers GitHub et le téléchargement choisi sont effectués. Aucun jeton ni contenu de discussion n’est envoyé.
- Le `FileProvider` n’expose que les APK du dossier de mise à jour. Les modèles et fichiers de dictée restent privés.
- Les versions de test marquées comme préversions sur GitHub sont exclues du canal stable. La première installation du canal stable se fait depuis [GitHub Releases](https://github.com/nnooiixx/minot/releases).

## Sources

- [GitHub — Get the latest release](https://docs.github.com/en/rest/releases/releases?apiVersion=2022-11-28#get-the-latest-release)
- [GitHub — Release assets et champ `digest`](https://docs.github.com/en/rest/releases/assets?apiVersion=2022-11-28)
- [Android — Publish your app et installation depuis des sources inconnues](https://developer.android.com/studio/publish)
- [Android — FileProvider](https://developer.android.com/training/secure-file-sharing/setup-sharing)
