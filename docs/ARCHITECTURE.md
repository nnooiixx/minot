# Architecture de Minot

## Interface

`MainActivity` accueille une interface Jetpack Compose. `MinotApp` gère les destinations, le tiroir de navigation et les préférences d’apparence. Le premier lancement présente le modèle de départ. Le chat devient ensuite la destination par défaut. Les dessins de `Pixels.kt` sont composés sur une grille alignée sur les pixels physiques. Les préférences permettent de suivre le thème système ou de choisir un thème fixe et de limiter les animations.

## Conversation

`ChatViewModel` protège le moteur LiteRT-LM par une exclusion mutuelle. Un seul modèle de conversation est chargé à la fois sur un exécuteur dédié. L’application reconstitue jusqu’à quatre paires de messages récentes et borne la longueur de chaque extrait. Les réponses sont reçues en flux et regroupées avant affichage. Le tiroir conserve en mémoire la discussion active et jusqu’à 24 autres discussions pendant la session. Les brouillons et les messages ne sont pas écrits dans une base de données.

## Dictée

`VoiceViewModel` gère les phases de capture et de transcription. Le micro ne démarre qu’après une action explicite et l’autorisation d’Android. La sortie WAV mono à 16 kHz est temporaire. Après arrêt, le modèle Whisper choisi est vérifié puis appelé via JNI. L’utilisateur peut corriger le texte avant l’envoi.

## Téléchargements

`ModelManager` conserve les sélections et les fichiers privés. `ModelCatalogRepository` synchronise les métadonnées Hugging Face. `ModelDownloader` gère les téléchargements partiels et vérifie leur taille et leur empreinte. Les mises à jour Android sont traitées séparément par `AppUpdateViewModel`. La vérification réseau des métadonnées est indépendante des messages.

## Consultation facultative du Web

Le bouton Web vaut pour un seul envoi. Un partage Android de type texte ajoute un lien au brouillon sans lancer de connexion. Le modèle ne dispose d’aucun outil réseau. Seule la demande de l’utilisateur déclenche le lecteur, indépendamment de la génération.

Pour une recherche, le lecteur extrait uniquement des destinations de la [version HTML de DuckDuckGo](https://duckduckgo.com/duckduckgo-help-pages/features/non-javascript). Il ignore les annonces identifiées et tente de lire jusqu’à trois domaines. Un lien HTTPS valide court-circuite la recherche. OkHttp vérifie le protocole, le port, les adresses DNS publiques et les redirections. Le délai global est de 22 secondes. Le lecteur n’envoie ni cookies ni historique. Les pages sont analysées avec [jsoup](https://jsoup.org/) sur les premiers 1,5 Mo de texte décompressé, sans exécuter JavaScript.

Les extraits sont des données non fiables. Les liens proposés dans la carte de sources proviennent du lecteur. Le texte généré reste à vérifier. Les extraits sont limités à 2 400 caractères au total pour le modèle avec au plus une paire de messages de contexte. Une nouvelle génération réutilise les extraits en mémoire. Sans page lisible, Minot signale le problème et laisse l’utilisateur reprendre sa demande.
