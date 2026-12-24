# Keep data model classes for JSON serialization
-keep class com.moonlight.android.data.** { *; }
-keepclassmembers class com.moonlight.android.data.** { *; }

# Kotlin serialization
-keep class kotlinx.serialization.** { *; }
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers @androidx.room.Entity class * { *; }

# Media3 / ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# NewPipeExtractor / Rhino
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-dontwarn java.beans.**
-dontwarn javax.script.**
# Só existem na JVM de desktop; no Android o Rhino usa o modo interpretado
-dontwarn jdk.dynalink.**
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }

# Código aberto: esconder nomes não protege nada e atrapalha ler erros e medir desempenho
-dontobfuscate

# O Google Cast acha esta classe pelo nome escrito no manifest
-keep class com.moonlight.android.ui.components.CastOptionsProvider { *; }
