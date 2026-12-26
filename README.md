# Minot

> **Ton IA de poche. Tout reste sur ton téléphone.**

Minot est un projet d’application Android qui réunit un **carnet vocal intelligent**, un **assistant IA local** et un moteur de recherche dans ses propres notes.

L’objectif est de permettre à chacun de capturer une idée, de la retrouver et de dialoguer avec une IA **sans dépendre d’un cloud** et sans exposer ses données personnelles.

Le nom **Minot**, qui évoque un enfant dans le parler provençal et marseillais, donne au produit l’image d’un petit compagnon du quotidien.

> **Statut du projet :** conception et initialisation. Les fonctions ci-dessous décrivent le produit visé et sa feuille de route ; elles ne sont pas encore implémentées.

## Proposition de valeur

| Besoin | Réponse apportée par Minot |
|---|---|
| Ne pas perdre une idée | Enregistrer rapidement une note vocale |
| Retrouver une information | Rechercher dans ses notes avec des mots naturels |
| Gagner du temps | Obtenir une transcription, un résumé et des points d’action |
| Dialoguer avec une IA | Utiliser un modèle embarqué sur le téléphone |
| Préserver sa vie privée | Privilégier le traitement local et le fonctionnement hors ligne |

## Fonctionnalités du MVP visé

### 1. Carnet vocal

- Enregistrer une idée, une réunion ou un pense-bête.
- Écouter, consulter et supprimer ses enregistrements.
- Retrouver l’historique de ses notes dans une interface simple.

### 2. Transcription locale

- Transformer une note audio en texte lorsque le moteur de reconnaissance vocale de l’appareil le permet.
- Conserver le texte avec l’enregistrement d’origine.
- Proposer une correction manuelle de la transcription.

### 3. Structuration intelligente

- Générer un titre et un résumé.
- Faire ressortir les décisions et les points d’action.
- Proposer des thèmes ou des étiquettes pour faciliter le classement.

### 4. Recherche et consultation

- Rechercher une note par mots-clés.
- Consulter le résumé, la transcription et l’audio depuis une même fiche.
- Filtrer les notes par thème ou par date.

### 5. Stockage sur l’appareil

- Conserver les notes et leurs métadonnées dans une base locale.
- Permettre à l’utilisateur de gérer et de supprimer ses données.

## Vision à terme

- **Discuter avec une IA 100 % locale**, sans connexion Internet.
- **Interroger ses notes en langage naturel**, par exemple : « Quelles sont les actions que j’ai notées cette semaine ? ».
- Mettre en place une **recherche sémantique**, capable de retrouver une note même avec des mots différents.
- Demander à Minot de **reformuler**, **développer** ou **synthétiser** une idée.
- Croiser plusieurs notes pour faire émerger des liens et des synthèses.
- Choisir un modèle local adapté aux capacités du téléphone.

## Exemples d’utilisation

- Après une réunion, enregistrer un compte rendu vocal puis retrouver automatiquement le résumé et les actions à mener.
- Capturer une idée en déplacement, puis la retrouver plus tard avec une question plutôt qu’avec un mot-clé exact.
- Demander à l’IA embarquée de faire évoluer un projet ou de préparer un plan, sans envoyer le contenu à un service externe.

## Confidentialité et fonctionnement local

Minot repose sur plusieurs principes produits :

- Les audios, transcriptions, notes et requêtes doivent pouvoir être traités **sur l’appareil**.
- Aucune fonction locale ne doit nécessiter un compte en ligne.
- Aucun repli vers un service cloud ne doit être effectué silencieusement.
- L’utilisateur doit pouvoir comprendre où une fonction est exécutée et supprimer ses données.
- Les fonctions dépendantes d’un modèle peuvent être limitées selon la compatibilité et les ressources de l’appareil.

## Contraintes techniques

L’exécution d’une IA directement sur Android dépend de plusieurs facteurs :

- mémoire et puissance disponibles sur le téléphone ;
- taille et format du modèle ;
- compatibilité du moteur de transcription ou d’inférence ;
- autonomie, latence et température de l’appareil.

Minot ne doit donc pas supposer qu’un grand modèle de langage fonctionnera sur tous les smartphones. Les capacités de l’appareil devront être détectées et les limites affichées clairement.

## Pistes techniques

Ces choix resteront à valider pendant le prototypage :

- **Kotlin** et **Jetpack Compose** pour l’application Android ;
- **Room** pour le stockage local structuré ;
- **WorkManager** pour les traitements différés ;
- **SpeechRecognizer** ou une version optimisée de **Whisper** pour la transcription ;
- **MediaPipe** ou **LiteRT** pour l’exécution de modèles embarqués ;
- des modèles de langage locaux compatibles avec les ressources de l’appareil.

## Feuille de route

- [ ] Initialiser le projet Android et son architecture.
- [ ] Créer les écrans de capture, d’historique et de détail d’une note.
- [ ] Implémenter l’enregistrement audio et le stockage local.
- [ ] Ajouter la transcription sur l’appareil.
- [ ] Expérimenter les résumés, les points d’action et les thèmes.
- [ ] Ajouter la recherche dans les notes.
- [ ] Prototyper une conversation avec un modèle de langage local.
- [ ] Permettre d’interroger les notes avec une IA locale.
- [ ] Mesurer la latence, la mémoire, la batterie et les limites de confidentialité.

## Hors scope initial

- Un simple chatbot dépendant d’une API cloud.
- Un compte utilisateur obligatoire.
- La collecte publicitaire ou la revente de données.
- La prise en charge de tous les modèles et de tous les téléphones dès le MVP.
