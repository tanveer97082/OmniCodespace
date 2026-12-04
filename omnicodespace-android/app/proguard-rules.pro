# OmniCodespace Phase 2 ProGuard / R8 Rules

-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class * {
    public static kotlinx.serialization.KSerializer serializer();
}
-keep class com.omnicodespace.ide.data.supabase.** { *; }
-keep class com.omnicodespace.ide.data.local.** { *; }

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
-dontwarn io.ktor.**
-dontwarn okhttp3.**
-dontwarn okio.**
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
