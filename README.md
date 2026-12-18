# CutFlow

A video editor for Android with a template feed and optional username + password accounts.

## Run Locally

**Prerequisites:**  [Android Studio](https://developer.android.com/studio)


1. Open Android Studio
2. Select **Open** and choose the directory containing this project
3. Allow Android Studio to fix any incompatibilities as it imports the project.
4. (Optional) Create a file named `.env` in the project directory to override `AUTH_BASE_URL` (see `.env.example`)
5. Remove this line from the app's `build.gradle.kts` file: `signingConfig = signingConfigs.getByName("debugConfig")`
6. Run the app on an emulator or physical device

## Automatic APK build (GitHub Actions)

Every push to GitHub triggers `.github/workflows/android-build.yml`, which builds the APK.
Download it from **Actions → latest run → Artifacts → CutFlow-debug-apk**.

Optional repository secrets: `AUTH_BASE_URL`, and `KEYSTORE_BASE64` + `STORE_PASSWORD` + `KEY_PASSWORD` for a signed release APK.

## Proxy media, timeline thumbnails, split (engine notes)

- **Proxy media** (`media/ProxyMediaManager.kt`): on import, sources above 1080p / 1920 px long side or ~40 Mbps get a
  720p-class H.264 proxy generated in the background (Media3 Transformer, original frame rate and audio kept). The
  original is only read. `MediaClip.proxyUri` / `PipLayer.proxyUri` hold the permanent link; `playbackUri` is what the
  preview decodes (proxy if its file exists, else the original), `activeUri` / `uri` is what export reads.
- **Thumbnails** (`ui/editor/ClipFilmstrip.kt`, `media/FilmstripCache.kt`): shared by the main and overlay tracks. Tile
  size comes from the media's own aspect ratio, tile count from the clip's width, frames from the source time under each tile.
- **Split** (`EditorTimelineHelpers.splitClipAt`): playhead -> source timestamp snapped to a whole source frame; only the
  clip list changes.
