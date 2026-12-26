-keep class fr.minot.core.MinotCore { *; }
-keep class fr.minot.ai.WhisperNative { *; }
-keep class com.google.ai.edge.litertlm.* { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
