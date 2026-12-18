# AndroidX, Compose, Room and WorkManager ship their own rules.
# Ktor references a few JVM-only classes that don't exist on Android; they're never used here.
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn io.ktor.util.debug.**
