# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisibleAnnotations
-dontnote kotlinx.serialization.**
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class * { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.financecontroller.**$$serializer { *; }
-keepclassmembers class com.financecontroller.** { *** Companion; }

# Room entities / SQLCipher
-keep class com.financecontroller.core.database.entity.** { *; }
-keep class net.zetetic.database.** { *; }
-dontwarn net.zetetic.database.**

# Ktor (CIO engine, reflection-free but uses ServiceLoader)
-keep class io.ktor.server.cio.** { *; }
-keep class io.ktor.serialization.** { *; }
-keepclassmembers class io.ktor.** { volatile <fields>; }
-dontwarn io.ktor.**
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn kotlinx.coroutines.debug.**

# Hilt / WorkManager workers
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
-keep class dagger.hilt.** { *; }

# Glance action callbacks are instantiated reflectively
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }

# ZXing
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

-repackageclasses
-allowaccessmodification
