# Catalogue de modèles Minot

## Principe

Minot sépare la découverte des modèles de leur exécution. Le catalogue local de secours est défini dans `app/src/main/java/fr/minot/ai/MinotModelCatalog.kt`. `ModelCatalogRepository` actualise ensuite les métadonnées depuis l’API publique Hugging Face et conserve le dernier résultat dans les préférences privées de l’application.

La synchronisation est déclenchée à l’ouverture de l’écran Modèles, avec un intervalle minimal de six heures. Le bouton d’actualisation force une nouvelle synchronisation. Une panne réseau ne supprime pas le catalogue local.

## Formats acceptés

| Usage | Format | Fichiers découverts |
|---|---|---|
| Transcription | whisper.cpp / GGML | `ggml-*.bin` du dépôt `ggerganov/whisper.cpp` |
| Conversation | LiteRT-LM | fichiers `.litertlm` CPU génériques des dépôts texte suivis |

Les fichiers dont le nom indique un paquetage GPU, NPU, Qualcomm, MediaTek, Google Tensor, Intel, Core AI, web, vision, audio ou embedding sont exclus de la découverte automatique. Les dépôts vision, multimodaux, audio, médicaux et embeddings sont également exclus des nouvelles découvertes.

## Catalogue initial

Le catalogue de secours contient 25 entrées :

- Whisper Tiny, Base, Small, Medium, Large v3 Turbo et Large v3, avec plusieurs quantifications.
- Gemma 3 270M et 1B, Qwen3 0.6B, Qwen2.5 1.5B, DeepSeek R1 1.5B, LFM3 1.7B, MiniCPM5 2B, SmolLM3 3B, Qwen3.5 2B et 4B, Gemma 4 E2B et E4B, Phi-4 Mini.

Les tailles et empreintes initiales ont été relevées sur l’API Hugging Face le 26 décembre 2026. Elles sont revérifiées lors de la synchronisation. Les fichiers sont contrôlés pendant le téléchargement avec SHA-256, puis une nouvelle fois avant le chargement du moteur natif.

## Compatibilité et sécurité

- Les variantes récentes et communautaires sont marquées expérimentales.
- La RAM affichée est une estimation conservative, pas une garantie de compatibilité.
- Les fichiers de 2 Gio ou plus demandent une confirmation supplémentaire.
- Les modèles communautaires sont stockés dans un sous-dossier séparé.
- Les téléchargements sont manuels, reprenables et supprimables.
- Les modèles ne sont pas intégrés dans l’APK.

## Sources

- [Hugging Face — API des modèles](https://huggingface.co/docs/hub/api)
- [LiteRT Community](https://huggingface.co/litert-community)
- [Whisper.cpp — modèles](https://github.com/ggml-org/whisper.cpp/blob/master/models/README.md)
- [LiteRT-LM Android](https://developers.google.com/edge/litert-lm/android)
- [Google Maven — litertlm-android](https://maven.google.com/web/index.html#com.google.ai.edge.litertlm:litertlm-android)
