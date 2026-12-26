# Architecture de Minot

## Interface

`MainActivity` accueille une interface Jetpack Compose. `MinotApp` gère les destinations, le tiroir de navigation et les préférences d’apparence. Le premier lancement présente le modèle de départ. Le chat devient ensuite la destination par défaut. Les dessins de `Pixels.kt` sont composés sur une grille alignée sur les pixels physiques. Les préférences permettent de suivre le thème système ou de choisir un thème fixe et de limiter les animations.

## Conversation

`ChatViewModel` protège le moteur LiteRT-LM par une exclusion mutuelle. Un seul modèle de conversation est chargé à la fois sur un exécuteur dédié. L’application reconstitue jusqu’à quatre paires de messages récentes et borne la longueur de chaque extrait. Les réponses sont reçues en flux et regroupées avant affichage. Le tiroir conserve en mémoire la discussion active et jusqu’à 24 autres discussions pendant la session. Les brouillons et les messages ne sont pas écrits dans une base de données.

## Dictée

`VoiceViewModel` gère les phases de capture et de transcription. Le micro ne démarre qu’après une action explicite et l’autorisation d’Android. La sortie WAV mono à 16 kHz est temporaire. Après arrêt, le modèle Whisper choisi est vérifié puis appelé via JNI. L’utilisateur peut corriger le texte avant l’envoi.

## Téléchargements

`ModelManager` conserve les sélections et les fichiers privés. `ModelCatalogRepository` synchronise les métadonnées Hugging Face. `ModelDownloader` gère les téléchargements partiels et vérifie leur taille et leur empreinte. Les mises à jour Android sont traitées séparément par `AppUpdateViewModel`. La vérification réseau des métadonnées est indépendante des messages.
