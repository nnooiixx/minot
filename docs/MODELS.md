# Catalogue de modèles Minot

## Principe

Minot sépare la découverte des modèles de leur exécution. Le catalogue local de secours est défini dans `app/src/main/java/fr/minot/ai/MinotModelCatalog.kt`. `ModelCatalogRepository` actualise ensuite les métadonnées depuis l’API publique Hugging Face et conserve le dernier résultat dans les préférences privées de l’application.

La synchronisation est déclenchée au démarrage, avec un intervalle minimal de six heures. Le bouton d’actualisation force une nouvelle synchronisation. Une panne réseau ne supprime pas le catalogue local.

## Formats acceptés

| Usage | Format | Fichiers découverts |
|---|---|---|
| Transcription | whisper.cpp / GGML | `ggml-*.bin` du dépôt `ggerganov/whisper.cpp` |
| Conversation | LiteRT-LM | fichiers `.litertlm` GPU / CPU des dépôts texte suivis |

Les autres paquets GPU, NPU, vision, audio ou embedding sont exclus de la découverte automatique. Les modèles suivants viennent d’une liste vérifiée :

- **NPU** : paquets compilés pour Snapdragon 8 Elite (SM8750) et 8 Elite Gen 5 (SM8850). Ils apparaissent uniquement sur la puce correspondante et ne possèdent pas de version CPU ou GPU.
- **Vision** : FastVLM 0.5B, Gemma 4 E2B et E4B, Qwen3.5 2B Vision.
- **Accès sous licence** : certains modèles demandent d’accepter leur licence sur Hugging Face et de fournir un jeton en lecture dans **Réglages**. Le jeton est chiffré et envoyé uniquement à `huggingface.co`.

## Catalogue initial

Le catalogue de secours contient notamment :

- Whisper Tiny, Base, Small, Medium, Large v3 Turbo et Large v3, avec plusieurs quantifications.
- Gemma 3 270M et 1B, Qwen3 0.6B, Qwen2.5 1.5B, DeepSeek R1 1.5B, LFM3 1.7B, MiniCPM5 2B, SmolLM3 3B, Qwen3.5 2B et 4B, Gemma 4 E2B et E4B, Phi-4 Mini.

Les tailles et empreintes initiales ont été relevées sur l’API Hugging Face le 26 décembre 2026. Elles sont revérifiées lors de la synchronisation. Les fichiers sont contrôlés pendant le téléchargement avec SHA-256, puis une nouvelle fois avant le chargement du moteur natif.

## Recherche par le sens

EmbeddingGemma 2 270M (165 Mo, licence Apache 2.0, processeur uniquement) est facultatif. Il compare des textes et ne rédige rien. Minot le décharge après une minute d’inactivité.

## Compatibilité et sécurité

- Les variantes récentes et communautaires sont marquées expérimentales.
- La RAM affichée est une estimation conservative, pas une garantie de compatibilité.
- La fiche du modèle indique sa taille avant le téléchargement.
- Les modèles communautaires sont stockés dans un sous-dossier séparé.
- Les téléchargements sont manuels, reprenables et supprimables.
- Les modèles ne sont pas intégrés dans l’APK.

## Sources

- [Hugging Face — API des modèles](https://huggingface.co/docs/hub/api)
- [LiteRT Community](https://huggingface.co/litert-community)
- [Whisper.cpp — modèles](https://github.com/ggml-org/whisper.cpp/blob/master/models/README.md)
- [LiteRT-LM Android](https://developers.google.com/edge/litert-lm/android)
- [Google Maven — litertlm-android](https://maven.google.com/web/index.html#com.google.ai.edge.litertlm:litertlm-android)
