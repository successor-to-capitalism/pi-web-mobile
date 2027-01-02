# Keep Kotlinx Serialization generated classes & companion serializers
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class * {
    public static kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.piwebmobile.**$$serializer { *; }
-keepclassmembers class com.piwebmobile.** {
    *** Companion;
}

# Keep GeckoView, Termux TerminalView, and PDN Engine classes (JNI & reflection)
-keep class org.mozilla.geckoview.** { *; }
-keep class org.mozilla.gecko.** { *; }
-keep class com.termux.terminal.** { *; }
-keep class com.termux.view.** { *; }
-keep class id.or.oo.pr.engine.** { *; }

# Keep OkHttp / Apache Commons Compress / Tukaani XZ
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.xz.**

# GeckoView WebAuthnTokenManager/WebAuthnUtils reference optional GMS FIDO classes,
# which are excluded via Gradle to avoid proprietary play-services-fido.
-dontwarn com.google.android.gms.fido.**
-dontwarn com.google.android.gms.tasks.**
