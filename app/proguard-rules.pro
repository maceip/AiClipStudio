# Clip Studio R8 Full-Mode ProGuard Rules

-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,AnnotationDefault

# Navigation 3 NavKeys & kotlinx.serialization models (including SavedStateHandle BeatDrafts)
-keep class com.clipstudio.core.model.StudioNavKey { *; }
-keep class com.clipstudio.core.model.StudioNavKey$** { *; }
-keep @kotlinx.serialization.Serializable class com.clipstudio.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
}
-keep,includedescriptorclasses class com.clipstudio.**$$serializer { *; }
-keepclassmembers class com.clipstudio.** {
    *** Companion;
}
-keepclasseswithmembers class com.clipstudio.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Hilt DI ViewModels, Workers & generated entry points
-keep @dagger.hilt.android.lifecycle.HiltViewModel class * { *; }
-keep @androidx.hilt.work.HiltWorker class * { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters, ...);
}

# Android 17 AppFunctions entry points, generated inventories & serializables
-keep class com.clipstudio.appfunctions.** { *; }
-keep @androidx.appfunctions.AppFunctionSerializable class * { *; }
-keep class * extends androidx.appfunctions.AppFunctionService { *; }
-keep class * implements androidx.appfunctions.internal.AppFunctionInventory { *; }
-keep class * implements androidx.appfunctions.internal.AppFunctionInvoker { *; }
-keep class * implements androidx.appfunctions.internal.AppFunctionSerializableFactory { *; }

# LiteRT / LiteRT-LM JNI native bindings
-keep class com.google.ai.edge.litert.** { *; }
-keep class com.google.ai.edge.litertlm.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class com.google.ai.edge.** {
    native <methods>;
}
-dontwarn com.google.ai.edge.litert.**
-dontwarn com.google.ai.edge.litertlm.**

# Room 3 & BundledSQLiteDriver
-keep class * extends androidx.room3.RoomDatabase { *; }
-keep class * extends androidx.room3.RoomDatabaseConstructor { *; }
-keep class com.clipstudio.core.data.db.**_Impl { *; }
-keep class androidx.sqlite.driver.bundled.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class androidx.sqlite.driver.bundled.** {
    native <methods>;
}

# Media3 Transformer & Custom GL Effects
-keep class androidx.media3.effect.** { *; }
-keep class androidx.media3.transformer.** { *; }
-keep class com.clipstudio.core.media.avatar.** { *; }

# OkHttp 5
-dontwarn okhttp3.**
-dontwarn okio.**
