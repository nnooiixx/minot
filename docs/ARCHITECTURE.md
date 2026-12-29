# Architecture de Groak

`MinotApplication` porte ce qui vit aussi longtemps que l’application : moteurs, historique, mémoire et lecteur Web. Les écrans passent par les ViewModel. Les tests remplacent uniquement le modèle, le réseau et le matériel.

## Conversation (`ai/`)

- `LiteRtEngine` charge un seul modèle à la fois, sur un exécuteur dédié. La conversation native reste ouverte entre deux messages : seul le nouveau texte est lu. Elle est reconstruite après une interruption, un nouvel essai ou un changement de discussion. Le modèle est déchargé après dix minutes d’inactivité ou à la demande d’Android.
- `Accelerator` choisit GPU puis CPU. Un paquet NPU n’est exécuté que sur la puce indiquée dans son nom. Une marque écrite avant chaque démarrage GPU ou NPU permet d’écarter le moteur si un pilote a arrêté le processus.
- `pick` choisit entre les modèles installés quand le choix automatique est actif. Dans une discussion, Groak peut passer à un plus grand modèle mais ne redescend qu’à la discussion suivante ou si le téléphone chauffe.
- `DeviceCare` réduit les fils d’exécution et la longueur des réponses selon la température, la batterie et l’économie d’énergie. Au-delà du seuil critique, Groak fait une pause.
- `WhisperEngine` garde Whisper chargé pendant cinq minutes. Le son reste en mémoire et n’est jamais écrit sur le disque.

## Conversation vocale (`voice/`)

`Ear` lit le micro et `Listener` sépare la voix du bruit ambiant. Les phrases terminées partent vers `Speaker` dès leur génération. Pendant que Groak parle, une voix franche et prolongée l’interrompt. L’annulation d’écho dépend du téléphone. L’amplitude du son synthétisé anime la bouche de la mascotte. La synthèse vocale est celle installée sur Android, limitée aux voix françaises hors ligne quand elles existent.

## Mémoire (`memory/`)

- `Vault` chiffre chaque fichier avec AES-256-GCM. La clé est protégée par Android Keystore et exclue des sauvegardes.
- Une discussion privée reste en mémoire vive, ignore et n’enrichit pas les préférences, ne lance aucune recherche automatique, et bloque les captures d’écran.
- Les préférences viennent uniquement de phrases explicites, comme « Retiens que… » ou « Appelle-moi… », ou de la page **Mémoire**. Chaque ajout peut être annulé.
- Quand une discussion devient trop longue pour le modèle, sa partie ancienne est résumée localement.
- La taille du contexte va de 4 096 à 32 000 jetons (`ai/Window.kt`). En automatique, elle suit la mémoire du téléphone. Après un échec de chargement ou un arrêt faute de mémoire, elle est divisée par deux avant que le moteur soit écarté.
- Le module `:long` contient [llama.cpp](https://github.com/ggml-org/llama.cpp) 1.2.0 (licence MIT) pour les modèles GGUF, jusqu’à 131 072 jetons. Gemma 4 E4B y demande environ 2,3 Go en plus du modèle. `Engines` ne garde qu’un moteur chargé. OpenCL vient du téléphone ; sans lui, le modèle tourne sur processeur, limité à 32 768 jetons.
- Le moteur long pose un repère avant chaque question. Un arrêt ou un nouvel essai y revient sans relire la discussion.
- Au premier chargement d’un modèle à contexte dynamique sur GPU, Groak lui fait recopier trois nombres placés après 2 048 jetons. En cas d’erreur il essaie le calcul sur 32 bits, puis signale que les chiffres sont peu fiables. Voir [LiteRT-LM 4001](https://github.com/google-ai-edge/LiteRT-LM/issues/4001).
- Les échanges sortis de la fenêtre restent cherchables : les plus proches de la question sont ajoutés à la demande (`memory/Context.kt`, `echoes`). Les autres discussions ne sont lues que si la question y renvoie, jamais depuis une discussion privée.
- Un résumé de document trop long pour une lecture se fait en parties, dont les notes sont ensuite réunies.

- `Backup` écrit une archive protégée par mot de passe (PBKDF2-SHA256, 600 000 tours, puis AES-256-GCM par blocs). Elle est vérifiée en entier avant toute restauration. Les jetons et les modèles n’y sont pas.

## Téléchargements (`ai/Downloads.kt`)

Les transferts appartiennent à l’application, pas à l’écran. Un service de premier plan `dataSync` affiche la progression. Une coupure est suivie de nouveaux essais espacés pendant trente minutes. Un refus définitif, comme une licence, n’est pas réessayé. Ce qui a commencé en Wi-Fi attend le Wi-Fi.

## Actions (`actions/`)

Des règles locales reconnaissent les minuteurs, réveils, rappels, événements et brouillons. Le modèle n’intervient pas et ne peut donc rien déclencher, même si une page Web ou un document le demande. Chaque action attend un accord. Les rappels sont chiffrés : l’alarme d’Android ne contient qu’un numéro. Les calculs utilisent `BigDecimal`.

## Recherche (`search/`)

`Meaning` garde pour chaque passage un vecteur de 256 octets, chiffré et supprimé avec le texte d’origine. `Finder` additionne les mots communs et la proximité de sens. Sans le modèle facultatif, seuls les mots comptent. Rien n’est calculé pour une discussion privée. `Shelf` conserve le texte des documents de la bibliothèque.

## Images et documents (`docs/`)

Les photos sont réduites et réencodées sans métadonnées. Le texte est lu par ML Kit sur le téléphone. Un modèle capable de voir reçoit aussi l’image. Pour les PDF, Word et fichiers texte, les passages les plus proches de la question sont transmis avec leur page. Les pages PDF numérisées passent par la reconnaissance de texte.

## Web (`web/`)

Un site cité dans la demande, avec ou sans `https://`, est lu directement, sans passer par un moteur. Une détection locale repère les questions qui semblent demander une information récente. Selon le réglage, Groak demande l’accord, cherche automatiquement ou reste hors ligne. Seuls les termes de recherche partent vers les moteurs, dans cet ordre : Brave si une clé est fournie, DuckDuckGo HTML, DuckDuckGo Lite, puis Wikipédia. Un moteur qui refuse est laissé au repos dix minutes. Groak n’essaie pas de contourner une vérification humaine.

OkHttp vérifie le protocole, le port, les adresses DNS publiques et chaque redirection. Le lecteur n’envoie ni cookies ni historique et n’exécute pas JavaScript. Les icônes viennent directement des sites lus. Les pages et documents sont signalés au modèle comme des données non fiables. Les sources affichées proviennent du lecteur, jamais du texte généré.

## Assistant du téléphone (`assistant/`)

Trois services sont exigés par Android. `MinotAssistant` et `MinotSessions` sont réservés au système par `BIND_VOICE_INTERACTION`. La session ouvre la conversation vocale par l’alias non exporté et ne lit pas l’écran. `MinotRecognition` fournit une dictée locale avec Whisper.

## Entrées Android

Le widget et les raccourcis passent par un alias non exporté : une autre application ne peut pas ouvrir le micro. Les partages acceptent un lien, des images, un PDF, un document Word ou du texte, et attendent toujours un appui sur **Envoyer**.

## Interface

`Theme.kt` porte les couleurs, les cinq bandes vertes (`Bands`) et les polices Geist. `MinotComponents.kt` regroupe les boutons, champs, panneaux et choix, et `Field.kt` les décors animés (horizon, houle, barre de progression, transitions).

`Frog.kt` dessine la rainette sans image : `aim` vise une posture selon l’humeur et le temps, `frog` la convertit en grille de 36 × 33 pixels. `Mascot` lisse le passage d’une posture à l’autre, à 30 images par seconde. Si les animations sont coupées, `stillPose` donne une posture fixe. Le widget et l’icône viennent de la même grille.

## Moteur long isolé

`LongService` héberge llama.cpp dans le processus `:long`. `RemoteLlama` lui parle par Binder, surveille chaque appel et lève `LongLost` si le processus meurt ou se bloque. Avant de disparaître, le code natif écrit la cause dans `moteur-long.txt`. `longRoutes` classe les façons d’ouvrir le modèle selon la mémoire libre : GPU, processeur rapide, processeur économe, puis fenêtres plus petites. `LlamaEngine` écarte la route fautive et reprend la réponse. Fermer le moteur arrête le processus, ce qui rend toute la mémoire.

## Recherche décidée par le modèle

Un modèle de plus de 1,9 Go reçoit la consigne de répondre `RECHERCHE: mots` quand il a besoin d’Internet. `ChatViewModel` retient cette ligne, `WebReader` cherche, puis le modèle répond dans la même conversation, avec deux recherches au plus. Méthode rapide : Brave si une clé existe, Exa, Parallel, puis le téléphone. Méthode locale : `HiddenBrowser` ouvre DuckDuckGo puis Qwant dans une WebView sans affichage et s’arrête si le moteur demande une vérification. Wikipédia passe en dernier, avec un contrôle de sujet plus strict.

## Enquête, météo et mini-applications

`web/Quest.kt` : le modèle propose quatre recherches, `WebReader` les lance l’une après l’autre, puis un seul appel rédige le rapport à partir de dix sites au plus. `web/Weather.kt` reconnaît une question de météo par des règles et répond sans modèle : Open-Meteo d’abord, MET Norway si le premier refuse. La carte est enregistrée en JSON dans `ChatMessage.card`. En cas de doute ou d’échec, la recherche ordinaire prend le relais. `ai/MiniApps.kt` détecte une demande d’application et enferme le HTML produit : politique de sécurité sans réseau, WebView sans fichiers, sans pont JavaScript.

## Connecteurs (`tools/`)

- **Ordres simples** : `phoneOrder` (`PhoneRules.kt`) comprend une phrase par des règles et `Phone` l’exécute, sans modèle.
- **Choix par le modèle** : au-delà de 1,9 Go, le modèle reçoit la liste des connecteurs (`toolsPrompt`). Il répond `CONNECTEUR: nom`, reçoit les outils de ce connecteur seulement (`stepPrompt`), puis écrit un appel JSON. Six étapes au plus par réponse. Mesuré avec Gemma 4 E4B : 19 demandes sur 19 bien orientées ; dire « connecteur d’abord, recherche sinon » était indispensable (7 sur 17 sans cela).
- **Serveurs MCP** : `Mcp.kt` parle « Streamable HTTP », avec `initialize` (2025-06-18) puis, si le serveur le refuse, le mode sans session de 2026-07-28. HTTPS public seulement, sans redirection. Pas de connexion OAuth. Adresses et jetons sont dans le coffre et hors des sauvegardes.
- **Résultats** : `condense` ramène une réponse de 30 000 caractères à quelques milliers, retire identifiants, images et consignes adressées à l’IA. Le reste est présenté au modèle comme des données.
- **Accords** : `Gate` suspend la réponse. Une lecture distante est montrée avant l’envoi, sauf service autorisé pour toujours. Un outil sans `readOnlyHint` demande chaque fois. Dès que la discussion contient des données du téléphone ou un fichier, chaque envoi et chaque recherche décidée par le modèle est montré de nouveau : un texte piégé ne peut pas les faire sortir en silence.

## Suivi en direct (`live/`)

`liveStatus` traduit l’état de la discussion en étape, texte et avancement. `LiveService` les affiche dans une notification de premier plan (style de progression et demande de mise en avant à partir d’Android 16) et garde le processeur éveillé. Une discussion privée n’y montre que l’étape.

## Vision du modèle long

Le module `mmproj` est un modèle de rôle `EYES`, téléchargé et supprimé avec son modèle. `nativeImage` l’ouvre le temps de lire une photo, ajoute environ 270 jetons au contexte, puis libère sa mémoire.

## Vitesse

- **Lecture à l’avance** : `ChatViewModel.brief` calcule les consignes, `ChatEngine.warm` les fait lire dès qu’une discussion vide s’ouvre. Le même calcul sert à la vraie question ; une différence fait simplement tout relire. Une discussion déjà lue de plus de 4000 jetons n’est jamais sacrifiée.
- **Écriture anticipée** (`minot_llama.cpp`, `advance`) : un petit modèle MTP qui partage la mémoire du grand propose jusqu’à trois jetons, ou une recherche de n-grammes recopie un passage déjà vu. Le grand modèle vérifie le tout en un seul calcul. À température nulle, le texte est identique avec et sans. Chaque méthode est chronométrée face à l’écriture simple et mise en veille si elle est plus lente. Un plantage retire d’abord le petit modèle, avant de réduire la fenêtre.
- **LiteRT** : l’anticipation est active sur GPU, et sur processeur pour les gros modèles, jusqu’à ce que le test de vitesse tranche.
- **Cœurs** : le test compare plusieurs nombres de cœurs et garde le meilleur. La chaleur peut toujours le réduire.
- **KleidiAI** : compilé dans le moteur long, choisi à l’exécution selon le processeur.

## La grenouille et le sujet

`Subject.kt` reconnaît le sujet d’un message par des mots clairs, sans modèle ; au moindre doute il ne dit rien. `Props.kt` dessine l’objet correspondant (écran, ardoise, poêle, carte, parapluie…). Pendant l’écriture, un bloc de code ouvert l’emporte. Pour la météo, l’attitude vient du ciel réellement annoncé. La notification suit la même règle, sauf pour une discussion privée, dont l’image ne révèle rien. L’historique utilise le même sujet pour choisir son dessin.

## Identifiants gardés

L’application s’appelle Groak depuis la 0.15. L’identifiant Android `fr.minot`, le paquet Kotlin, la clé de signature et les noms de fichiers internes restent inchangés : sans eux, Android installerait une seconde application vide.

## Modèles longs sur GPU et changement de modèle (0.16)

- **Fenêtre qui grandit** : sur GPU, `LlamaEngine` ouvre 16 384 jetons, puis double la fenêtre quand la discussion le demande (`grow`, `grownWindow`). `nativeResize` copie l’état, ferme l’ancien contexte, ouvre le nouveau et rend l’état : rien n’est relu. Le petit modèle d’anticipation s’ouvre avant la restauration, car il partage cette mémoire et l’efface en s’ouvrant.
- **Passage au processeur** : si le GPU n’a plus de place, les poids sont relus depuis le fichier et l’état est rendu à un contexte en 16 bits, le format du GPU. La discussion suivante repart sur GPU. Un échec écarte les routes GPU six heures et rouvre le modèle directement sur processeur.
- **Priorité à l’écran** : `polite_gpu.c` ajoute l’indication `cl_qcom_priority_hint` basse à la création du contexte OpenCL, si le pilote la connaît. Les fils de calcul ont une priorité un peu plus faible que l’affichage. `Calm` ralentit les dessins animés pendant un chargement ou un calcul sur GPU.
- **Programmes OpenCL** : gardés dans `codeCacheDir/gpu`, vidé par Android à chaque mise à jour.
- **Changement de modèle** : `ChatViewModel.switched` prépare le nouveau modèle dès le choix. `hurry` arrête l’ouverture en cours d’un modèle long dont personne ne veut plus, sans la compter comme une panne.

## Contexte, questions et apprentissage (0.17)

- **Ville** (`place/Whereabouts.kt`) : seule la position approximative est demandée, au premier besoin. La ville est cherchée dans `assets/villes.dat` (73 000 villes de [GeoNames](https://www.geonames.org), CC BY 4.0 : pays, nom, latitude et longitude en centièmes, population en log), sans Internet et sans rien écrire. La distance est divisée par une taille tirée de la population : une grande ville s’étend plus loin qu’un village. La météo reçoit les coordonnées de la ville, jamais celles du téléphone.
- **Contexte du moment** (`tools/Inquiry.kt`) : heure et ville sont ajoutées à la question, jamais aux consignes, car des consignes modifiées font relire toute la discussion. Les modèles de moins de 1,9 Go ne les reçoivent que si la question en parle.
- **Questions** : un modèle capable peut répondre `QUESTION: … | choix | choix`. Groak affiche la question et des boutons ; la réponse est un message ordinaire. Mesuré avec Gemma 4 E4B : sur quatre demandes vagues, trois donnent des choix et la quatrième une question en toutes lettres ; les demandes claires n’en déclenchent pas. À l’oral, cette consigne est absente.
- **Apprentissage** (`memory/Learning.kt`), coupé par défaut : au repos, `learn()` donne au modèle les seuls messages de l’utilisateur, sans citation, fiction, texte à traduire ni message sensible. Trois discussions au plus par passage, 140 jetons de réponse, et rien si aucun message ne parle à la première personne. Chaque fait est gardé seulement si les deux tiers de ses mots viennent des messages : Gemma 4 E2B remplit volontiers des lignes « non mentionné ». Un fait demandé explicitement n’est jamais remplacé par un fait appris.
- **Place** : 60 faits appris au plus. Ceux qui tiennent dans `Rooms.facts` vont dans les consignes, figés pour la durée de la discussion ; les autres accompagnent seulement une question qui leur ressemble.
