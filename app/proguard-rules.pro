# ============================================================
# R8 / ProGuard 规则（纯本地离线版：仅 kotlinx.serialization + Room）
# ============================================================

# kotlinx.serialization（官方推荐 + @Serializable 数据类保留）
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.**
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
    @kotlinx.serialization.Serializable <methods>;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer();
}
-keep,includedescriptorclasses class *$$serializer { *; }
-if @kotlinx.serialization.Serializable class ** {
    static <1>$Companion Companion;
}
-keepclassmembers class <1>$Companion {
    <1> create(...);
    kotlinx.serialization.KSerializer serializer();
    java.lang.Object deserialize(...);
}
-keep @kotlinx.serialization.Serializable class * { *; }

# Hilt / Room（AGP consumer rules 之外的兜底）
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }
