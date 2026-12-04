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

Release signing is optional and is configured by GitHub Actions secrets:

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

## GitHub Actions

The [Android APK workflow](.github/workflows/build-release-apk.yml) builds debug APKs and signed release APKs when signing secrets are available. APK artifacts are uploaded to the workflow run.
