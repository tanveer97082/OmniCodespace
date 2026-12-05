# OmniCodespace Phase 2 ProGuard / R8 Rules

-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepattributes Signature
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# Kotlin serialization and reflection-based serializers
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class **$$serializer { *; }
-keepclassmembers class **$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class * {
    public static ** Companion;
    public static kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class * {
    *;
}

# Supabase data-transfer models use Kotlin serialization metadata.
-keep class com.omnicodespace.ide.data.supabase.** { *; }
-keep class io.github.jan.supabase.** { *; }
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**

# Room-generated implementations reference entity fields and DAO methods.
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.omnicodespace.ide.data.local.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# OkHttp and Okio service loading / TLS internals.
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# NanoHTTPD and WebSocket classes are referenced by the embedded server.
-keep class fi.iki.elonen.** { *; }
-keep class org.nanohttpd.** { *; }
-dontwarn fi.iki.elonen.**

# AndroidX Credential Manager & Google Identity
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }

# JGit Transport & Crypto Providers
-keep class org.eclipse.jgit.** { *; }
-dontwarn org.eclipse.jgit.**
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn javax.naming.**
-dontwarn org.bouncycastle.**

# Ktor / OkHttp / Commons Compress / Tukaani XZ
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.xz.**

# Java Terminal PTY, ANSI Parser, Archive Extractor, Security Vault, Embedded Web IDE Server
-keep class com.omnicodespace.ide.terminal.** { *; }
-keep class com.omnicodespace.ide.security.** { *; }
-keep class com.omnicodespace.ide.util.** { *; }
-keep class com.omnicodespace.ide.server.** { *; }
-keep class com.omnicodespace.ide.ui.editor.CodeEditorView { *; }
-keep class com.omnicodespace.ide.ui.terminal.NativeTerminalView { *; }
-keep class com.omnicodespace.ide.data.mcp.** { *; }
-keep class com.omnicodespace.ide.data.autonomous.** { *; }
-keep class com.omnicodespace.ide.data.build.** { *; }
-dontwarn fi.iki.elonen.**
-dontwarn com.google.zxing.**
