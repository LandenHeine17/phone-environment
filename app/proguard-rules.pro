# AndroidX, Compose, Room and WorkManager ship their own rules.
# Ktor references a few JVM-only classes that don't exist on Android; they're never used here.
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn io.ktor.util.debug.**

# M13 on-phone model: LiteRT-LM calls into native code and reads its own classes by reflection (gson).
-keep class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**
-keep class com.google.gson.** { *; }
-dontwarn com.google.gson.**
-dontwarn kotlin.reflect.jvm.internal.**
