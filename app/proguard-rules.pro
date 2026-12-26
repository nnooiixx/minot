-keep class fr.minot.ai.WhisperNative { *; }
-keep class com.google.ai.edge.litertlm.* { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-dontwarn com.gemalto.jp2.**
