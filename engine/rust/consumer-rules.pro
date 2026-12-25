# T07 Rust UniFFI 引擎（供开启 minify 的 release 包继承；R8 细节由 T10 收口）
-keep class uniffi.fitness_engine_rust.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure {
    public *;
}
-keepclasseswithmembernames class * {
    native <methods>;
}
-keepattributes *Annotation*
