# Proguard / R8 rules for :app & :core modules (Euthopiar TV)
-keepattributes JavascriptInterface, *Annotation*, InnerClasses, Signature, EnclosingMethod, SourceFile, LineNumberTable, RuntimeVisibleAnnotations, AnnotationDefault

# Preserve JavascriptInterface bridges used by HeadlessWebResolver and YouTube player
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Native P2P / QuickJS engines & coroutines
-keep class com.nuvio.engine.** { *; }
-keep class com.dokar.quickjs.** { *; }
-keep class com.whl.quickjs.** { *; }
-keep class com.quickjs.** { *; }
-keep class app.cash.quickjs.** { *; }
-keep class kotlin.coroutines.jvm.internal.SpillingKt { *; }

# Keep Media3 FFmpeg audio extension renderer constructor & class name for reflection and ordering checks
-keep class androidx.media3.decoder.ffmpeg.** { *; }

# Kotlinx Serialization (@Serializable models across :app & :core)
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class com.euthopiar.** { *; }
-keep class com.euthopiar.**$Companion { *; }
-keep class com.euthopiar.**$$serializer { *; }

# Keep Room Entities & DAOs
-keep @androidx.room.Entity class com.euthopiar.** { *; }
-keep @androidx.room.Dao interface com.euthopiar.** { *; }

# Keep Google Credentials / Play Services Identity flows cleanly under R8 minification
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-keep class com.google.android.gms.auth.api.** { *; }
-keep class com.google.android.gms.common.** { *; }
-keep class com.google.android.gms.tasks.** { *; }

# Euthopiar TV Phone Companion (NanoHTTPD / NanoWSD server, NSD & protocol models)
-keep class fi.iki.elonen.** { *; }
-keep class com.euthopiar.tv.ecosystem.** { *; }

# Preserve YouTube player JS bridge & ZXing QR generator
-keep class com.pierfrancescosoffritti.androidyoutubeplayer.** { *; }
-keep class com.google.zxing.** { *; }

# Suppress benign OkHttp / Conscrypt / BouncyCastle / JSR-305 warnings
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
