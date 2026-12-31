# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class app.tryfolio.**$$serializer { *; }
-keepclassmembers class app.tryfolio.** { *** Companion; }
-keepclasseswithmembers class app.tryfolio.** { kotlinx.serialization.KSerializer serializer(...); }

# Bridge of the financial knowledge web app
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }

# Own code stays complete and under its name (serialisation, widgets, work requests); R8 optimises
# mainly the libraries such as Compose
-keep class app.tryfolio.** { *; }

# ZSTD for Parquet (zstd-jni): classes and JNI accesses stay
-keep class com.github.luben.zstd.** { *; }
-keepclassmembers class * { native <methods>; }
