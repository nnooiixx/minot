# Composants 0.6

| Domaine | Composants |
| --- | --- |
| Interface | Kotlin, Jetpack Compose, Material 3, Canvas, RemoteViews pour le widget |
| Exécution | ViewModel, StateFlow et coroutines |
| Chat | LiteRT-LM Android sur GPU ou CPU, LiteRT et Qualcomm QNN pour les modèles NPU |
| Voix | AudioRecord, whisper.cpp 1.9.6 via JNI, synthèse vocale Android |
| Images et documents | CameraX, ML Kit Text Recognition (modèle latin intégré), PdfBox-Android |
| Web | OkHttp, jsoup et partage Android |
| Stockage | Fichiers AES-GCM avec clé Android Keystore, préférences pour la configuration |
| Tests | JUnit, Robolectric et tests d’interface Compose sur la JVM |

Les versions sont définies dans [le catalogue Gradle](../gradle/libs.versions.toml). Les versions SDK, NDK et CMake sont fixées dans [le module Android](../app/build.gradle.kts).

## Bibliothèques Qualcomm

L’APK ARM64 contient le code objet Qualcomm AI Runtime nécessaire aux NPU V79 et V81. Il n’est pas libre : la [licence Qualcomm AI Stack](https://www.qualcomm.com/agreements) autorise sa distribution uniquement en code objet, intégré à une application. Relis cette licence avant une distribution commerciale. Pour produire une version sans NPU, retire `npu-qualcomm` et `qnn-runtime` des dépendances : l’APK sera aussi nettement plus léger.
