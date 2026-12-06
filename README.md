# XAIV's BAOBAPP (Android)

Pick an image, crop it, send it to the stream. Every post becomes a new frame in which earlier posts and earlier
frames shrink into smaller tiles: a growing, fractal "feed history" grid, made automatically instead of by hand.

- Add images with the photo picker, or share them from any app (gallery, browser, Telegram) to XAIV's BAOBAPP.
- Crop by dragging (drag inside to move, drag a corner to resize); no selection sends the whole image.
- Feed view (Xav's method: a grid that screenshots itself) and Frames view; a Style menu (Xav, Calm, Mosaic…) and sliders such as **Uneven splits** and **History mix**.
- Telegram button with a toggle: only the clean frame, or the whole screen with the interface.
- Play the stream, reshuffle, undo, save a frame or a contact sheet of the newest 24 to Pictures.
- Version info with notes per version, and the language (English, Français, Nederlands) under the version badge.

The engine (`BaobabEngine.kt`) is a 1:1 port of the Mac version and gives the same layouts for the same seeds.

## Build

Needs the Android SDK (compileSdk 37) and JDK 17+ (Android Studio's bundled JDK works).

```bash
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk (debug-signed, installs directly)
```

## Download and updates

Get the newest APK from [Releases](https://github.com/pixenwave/xaivs-baobapp-android/releases/latest). The app checks this page itself and shows a small "↑ v…" badge when a newer version is out. Mac builds are tagged `mac-v…`.
