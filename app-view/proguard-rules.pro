# GapVault 发布构建混淆规则（观察端）。
#
# 覆盖 JNI / native 绑定与反射敏感的第三方库；业务代码保持默认优化。

# 任何包含 native 方法声明的类不得裁剪或重命名。
-keepclasseswithmembernames class * {
    native <methods>;
}

# BDK（bdk-android / bdk-jvm）：JNI 绑定类与方法名必须保留。
-keep class org.bitcoindevkit.** { *; }
-dontwarn org.bitcoindevkit.**

# bcur（BC-UR 编解码）。
-keep class com.gorunjinian.bcur.** { *; }
-dontwarn com.gorunjinian.bcur.**

# BouncyCastle（secp256k1 / Keccak / PBKDF2 实现）。
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# JNA（BDK JVM 侧本地库绑定）。
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { *; }
-dontwarn com.sun.jna.**

# WalletConnect SDK：协议消息反射与序列化。
-keep class com.walletconnect.** { *; }
-dontwarn com.walletconnect.**

# 保留枚举序列化相关的默认行为。
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# 保留 Parcelable 的 CREATOR 字段（Compose Navigation 参数传递）。
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
