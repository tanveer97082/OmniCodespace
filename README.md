# OmniCodespace

OmniCodespace is a native Android IDE application built with Kotlin, Android XML views, Hilt, Room, and Supabase.

## Requirements

- Android Studio or JDK 17
- Android SDK Platform 35
- Android SDK Build Tools 35.0.0
- Gradle 8.10.2

## Build locally

```bash
cd omnicodespace-android
./gradlew assembleDebug
```

The debug APK is created at:

```text
omnicodespace-android/app/build/outputs/apk/debug/app-debug.apk
```

## Configuration

The app reads configuration from environment variables or `local.properties`:

- `SUPABASE_URL`
- `SUPABASE_ANON_KEY`
- `GOOGLE_WEB_CLIENT_ID`

Release signing uses these GitHub Actions secrets for a stable production signing identity:

- `KEYSTORE_BASE64`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

If any production signing secret is missing, CI creates a one-run signing key and uses Android `zipalign` and `apksigner` to publish an installable APK. That fallback key is intentionally random and ephemeral: fallback APKs cannot be updated in place by later builds. Configure all four production secrets before distributing releases or using in-app updates.

The [Android APK workflow](.github/workflows/build-release-apk.yml) publishes signed release APKs to GitHub Releases and uploads them as workflow artifacts. Set `SUPABASE_URL`, `SUPABASE_ANON_KEY`, and `GOOGLE_WEB_CLIENT_ID` as Actions secrets or variables to populate the generated `BuildConfig` fields. Values compiled into an Android app are extractable; never provide server-side service-role keys.

## Secret scanning

The GitHub workflow scans tracked files before building. To enable the staged-file guard for local commits, run:

```bash
git config core.hooksPath .githooks
```

Android cleartext traffic is disabled except for loopback. Android's Network Security Configuration matches hostnames, not RFC1918 CIDR ranges, so private LAN IP ranges cannot be safely allowlisted there; use HTTPS for outbound connections to LAN services.
