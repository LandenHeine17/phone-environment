# AndroidX, Compose, Room and WorkManager ship their own rules.
# Ktor references a few JVM-only classes that don't exist on Android; they're never used here.
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn io.ktor.util.debug.**

# Shizuku extras: ShizukuExtras calls Shizuku.newProcess by reflection, and Shizuku's binder
# classes are looked up by name, so keep the library whole (it's small).
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.server.** { *; }
-dontwarn rikka.shizuku.**
