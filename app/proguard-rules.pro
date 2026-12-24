# ============================================================
# R8 / ProGuard 规则（T10 收口：序列化、Retrofit/OkHttp、Hilt/Room、JNA/UniFFI、微信/支付宝）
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
# DTO 与引擎 Serializable 模型保留字段与名称，避免反射/插件序列化丢字段
-keep @kotlinx.serialization.Serializable class * { *; }

# Retrofit / OkHttp（KEEP 注解接口方法签名）
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault
-keepclassmembers,allowshrinking interface * {
    @retrofit2.http.* <methods>;
}
-keep,allowobfuscation interface * extends retrofit2.http.* { *; }
-keep class retrofit2.** { *; }
-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**

# Hilt / Room（AGP consumer rules 之外的兜底）
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }

# UniFFI 0.33 / JNA 5.14（uniffi.* 包与 Structure 字段、native 方法、Callback 接口不被裁剪混淆）
-keep class uniffi.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure {
    *;
}
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep interface * extends com.sun.jna.Callback { *; }
-keep class * implements com.sun.jna.Callback { *; }
-keep,allowobfuscation class * extends com.sun.jna.Structure$ByValue { *; }
-dontwarn com.sun.jna.**
-dontwarn uniffi.**

# 微信 OpenSDK（官方推荐 keep）
-keep class com.tencent.mm.opensdk.** { *; }
-keep class com.tencent.wxop.** { *; }
-keep class com.tencent.mm.sdk.** { *; }
-dontwarn com.tencent.mm.**

# 支付宝 SDK（官方推荐 keep）
-keep class com.alipay.** { *; }
-keep class com.alipay.android.** { *; }
-keep class com.alipay.sdk.** { *; }
-dontwarn com.alipay.**
-dontwarn com.ut.device.**
-dontwarn com.ta.utdid2.**
