# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class app.tryfolio.**$$serializer { *; }
-keepclassmembers class app.tryfolio.** { *** Companion; }
-keepclasseswithmembers class app.tryfolio.** { kotlinx.serialization.KSerializer serializer(...); }

# Bruecke der Finanzwissen-Web-App
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }

# Eigener Code bleibt vollstaendig und unter seinem Namen (Serialisierung, Widgets, Arbeitsauftraege); R8 optimiert
# vor allem die Bibliotheken wie Compose
-keep class app.tryfolio.** { *; }

# ZSTD fuer Parquet (zstd-jni): Klassen und JNI-Zugriffe bleiben
-keep class com.github.luben.zstd.** { *; }
-keepclassmembers class * { native <methods>; }
