# Build Jarvis for Android

This repository contains the Android app source and a GitHub Actions workflow that builds an installable debug APK.

## Build the APK
1. Upload and extract this ZIP so that `app`, `gradle`, `build.gradle.kts`, `settings.gradle.kts`, and `.github` are directly at the repository root. Do not put them inside an extra `JarvisApp` folder.
2. Open the repository's **Actions** tab.
3. Select **Build Jarvis Android APK** and tap **Run workflow** (or wait for the first push build).
4. When the run finishes successfully, open it and download the **Jarvis-debug-apk** artifact.
5. Extract the downloaded artifact ZIP on your Android phone and tap `app-debug.apk` to install it.

## Important
- Android may ask you to allow installation from the browser or file manager you used. Only enable this for the app you trust, then turn it off again if you prefer.
- On first launch, grant only the permissions you understand and need. Accessibility, notification access, microphone, SMS, and call-screening access are powerful permissions; enable them only if you trust the source and want those features.
- This project requires Android 8.0 (API 26) or newer.
- This is a debug APK, suitable for personal testing. It is not a Play Store release.
