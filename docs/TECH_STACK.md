# Composants 0.5

| Domaine | Composants |
| --- | --- |
| Interface | Kotlin, Jetpack Compose, Material 3, Canvas |
| Exécution | ViewModel, StateFlow et coroutines |
| Web | OkHttp, jsoup et partage Android de liens HTTPS |
| Chat | LiteRT-LM Android sur CPU |
| Dictée | AudioRecord, WAV 16 bits, whisper.cpp 1.9.6 et JNI |
| Stockage | Fichiers privés pour les modèles, préférences pour la configuration, mémoire pour les discussions |
| Tests | JUnit, vérification de l’APK et diagnostic réseau sur la branche de test |

Les versions Kotlin, AGP, Compose et LiteRT-LM sont définies dans [le catalogue Gradle](../gradle/libs.versions.toml). Les versions SDK, NDK et CMake sont fixées dans [le module Android](../app/build.gradle.kts).

La suppression du carnet permet de retirer Room, KSP, la chaîne de compilation Rust et les bibliothèques de recherche de notes. Ces outils ne sont plus requis pour compiler Minot.
