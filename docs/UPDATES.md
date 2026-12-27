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

L’APK de mise à jour doit être signé avec la même clé que l’application installée. Une APK signée avec une autre clé sera refusée par Android ; dans ce cas, conserve les données importantes avant toute réinstallation. Bêtas et version stable partagent l’identifiant `fr.minot` et la même clé : chacune met à jour la précédente et garde les discussions, les réglages et les modèles. Android refuse le retour à une version antérieure sans désinstallation.

## Limites et confidentialité

- L’API publique GitHub est appelée sans jeton et peut appliquer des limites de débit. Les erreurs automatiques restent discrètes ; une vérification manuelle affiche le problème.
- Seules des requêtes HTTPS vers GitHub et le téléchargement choisi sont effectués. Aucun jeton ni contenu de discussion n’est envoyé.
- Le `FileProvider` n’expose que les APK du dossier de mise à jour. Les modèles et les discussions restent privés.
- Les préversions sont exclues du canal stable, sauf si le réglage **Proposer aussi les bêtas** est actif. La première installation du canal stable se fait depuis [GitHub Releases](https://github.com/nnooiixx/minot/releases).

## Sources

- [GitHub — Get the latest release](https://docs.github.com/en/rest/releases/releases?apiVersion=2022-11-28#get-the-latest-release)
- [GitHub — Release assets et champ `digest`](https://docs.github.com/en/rest/releases/assets?apiVersion=2022-11-28)
- [Android — Publish your app et installation depuis des sources inconnues](https://developer.android.com/studio/publish)
- [Android — FileProvider](https://developer.android.com/training/secure-file-sharing/setup-sharing)

## Bêtas automatiques

Chaque changement de `distribution/version.txt`, sur `minot-web-050` ou sur la branche de développement, déclenche [`beta.yml`](../.github/workflows/beta.yml). Le workflow lance les tests, compile l’APK, le signe avec la clé de Minot et publie la préversion `vX.Y.Z-beta.N` avec le contenu de `distribution/notes.md`. Une version qui possède déjà une bêta n’est pas republiée. Si la publication échoue, le correctif suivant dans `app/` la relance.

Une bêta remplace la version installée. Son code de version vaut `base × 100 + N`, et celui de la stable `base × 100 + 99` : augmente la base dans `app/build.gradle.kts` à chaque version. Avant de publier, le workflow vérifie l’identifiant, le certificat et que le code dépasse celui de la stable et de la bêta précédentes. Les bêtas antérieures à la 0.11.1 avaient chacune leur identifiant et une clé jetable : elles ne peuvent pas être mises à jour. À partir de la version 0.8, le réglage **Proposer aussi les bêtas** les ajoute à la mise à jour intégrée. Il s’active en installant une bêta et inactif dans la version stable. Minot lit alors `releases?per_page=30` et retient la version la plus haute ; à numéro égal, la stable l’emporte. Une version antérieure à la 0.8 ne voit que les versions stables.

## Publier une version stable depuis GitHub

Écris le numéro de la version, déjà présent dans `distribution/version.txt`, dans `distribution/stable.txt`. [`stable.yml`](../.github/workflows/stable.yml) vérifie la clé, lance les tests, compile, signe puis publie `minot-app.apk`. Les applications installées proposent alors la mise à jour. La publication s’arrête si la clé n’est pas celle de `distribution/certificate.sha256` ou si le code de version n’augmente pas.

La clé est dans deux secrets GitHub Actions : `MINOT_KEYSTORE` (fichier `.p12` en base64) et `MINOT_KEYSTORE_PASSWORD`. Toute personne pouvant modifier les workflows du dépôt peut s’en servir : limite les accès en écriture. Garde deux copies de la clé hors de GitHub, qui ne permet pas de la relire.

## Publier une version stable avec une clé hors ligne

La branche `minot-web-050` sépare la compilation de la signature. La clé privée et son mot de passe restent en dehors du dépôt et des serveurs de compilation. Préserve deux sauvegardes sécurisées de la clé. Place le mot de passe dans un gestionnaire séparé. Le certificat public attendu est identifié par [son empreinte SHA-256](../distribution/certificate.sha256).

1. Incrémente `versionCode` et `versionName` dans le module Android, puis change `distribution/version.txt` et `distribution/notes.md`. Pousse ces changements ensemble sur la branche. La préparation produit un fichier ZIP nommé `minot-production`, conservé un jour.
2. Télécharge ce ZIP depuis l’exécution réussie et compare son SHA-256 à celui indiqué par GitHub. Vérifie que `revision.txt` correspond au commit attendu et que les empreintes des fichiers correspondent au journal. Extrais les fichiers en dehors du dépôt.
3. Sur une machine de confiance avec Git, Bash, Java 17 ou supérieur, les outils Android 36.0.0 et `ANDROID_HOME`, exécute la commande suivante. Remplace les chemins par les chemins réels et fournis l’identifiant numérique de l’artefact. Le dernier argument est le chemin d’un fichier local contenant uniquement le mot de passe, sur une ligne.

```bash
bash distribution/sign.sh /dossier/extrait ID_ARTEFACT /coffre/minot.p12 /coffre/mot-de-passe.txt
```

4. Contrôle les deux fichiers générés. `distribution/signature.patch` contient uniquement la différence publique entre l’APK non signé et l’APK signé. `distribution/approved.json` indique l’artefact, le commit et les deux empreintes. Le commit de ces deux fichiers sur la branche autorise la publication.
5. Le workflow de publication reconstitue l’APK signé, vérifie son empreinte et son certificat avec `apksigner`, puis crée la release stable sur le commit compilé. Il vérifie ensuite le canal de mise à jour et télécharge publiquement le fichier pour comparer son empreinte.

En cas d’erreur après publication, vérifie d’abord la release existante. Ne réutilise pas un tag déjà publié pour un autre APK. Une correction nécessite une version et un code de version supérieurs.
