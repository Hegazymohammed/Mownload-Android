<p align="center">
  <img src="docs/icon.png" width="110" alt="Mownload icon">
</p>

<h1 align="center">Mownload for Android</h1>

<p align="center">
  Download videos and playlists from YouTube and 1000+ websites on your Android phone.<br>
  Kotlin + Jetpack Compose, powered by <a href="https://github.com/yt-dlp/yt-dlp">yt-dlp</a>
  (via <a href="https://github.com/JunkFood02/youtubedl-android">youtubedl-android</a>).
  Also available as a <a href="https://github.com/Hegazymohammed/Mownload">Windows app</a>.
</p>

## Features

**New in 1.3**
- **Built-in player:** videos with picture-in-picture and 0.5–2× speed; music keeps playing with the screen off (notification and lock-screen controls); sleep timer
- **🎵 Music tab:** your MP3s with cover art, Play all and Shuffle
- **🔒 Private vault:** hide videos from the gallery, unlocked with your fingerprint, face or screen lock
- **📊 Storage manager:** space used, biggest files, duplicate finder
- **🌙 Night downloads:** downloads wait for the hours you choose (when data is cheaper)
- **💻 Send to PC over Wi-Fi:** scan a QR code with your computer and download your files in any browser. Nothing to install
- **🧒 Kids-safe mode:** blocks adult sites, turns on YouTube Restricted Mode and Google SafeSearch, hides the vault, and needs a parent PIN to change
- **Tablets, foldables, Chromebooks and Android TV:** side navigation on large screens, TV launcher support

**Everything else**
- **English and العربية** (full right-to-left layout). Follows the phone's language, or switch in Settings
- **See the size before you download:** every quality shows its file size ("720p · 48 MB")
- **📶 Wi-Fi only** option to save mobile data. Downloads start automatically when Wi-Fi connects
- **Automatic updates:** Mownload tells you when a new version is out and installs it in one tap
- **Copied a link?** Mownload offers to download it as soon as you open the app
- **Start page** with shortcuts to YouTube, Instagram, TikTok, Facebook, X and more, and a short first-run guide
- **Built-in YouTube browser** (Browse tab): watch and search YouTube inside the app, and a **⬇ Download** button appears on every video, Short and playlist
- **Share → Mownload** from the YouTube app, Chrome, Instagram, TikTok… or paste a link
- Quality: Best, 4K, 1440p, 1080p, 720p, 480p, 360p, or **MP3 audio**
- **Subtitles:** off, a separate `.srt` file, or embedded in the video, in the languages you choose
- **Playlists:** tick the videos you want. They're saved as `01 - …`, `02 - …` in a folder named after the playlist
- **⚡ Fast mode:** each file downloads over 16 connections (aria2c), with an automatic fallback if a site doesn't allow it
- **Smart queue:** 2 downloads at a time (1–5 in Settings), in order
- **Pause / Resume / Cancel**, and unfinished downloads continue after you restart the app
- Downloads keep going in the background, with a progress notification
- **Choose the save folder:** any folder or the SD card (default `Download/Mownload`)
- **History:** every finished download, with search, open, share and delete
- **Light / dark theme** that follows your phone (or pick one)
- **Fast start:** the screen opens instantly, and the engine updates itself at most once a day

## Install
1. Download the APK from **[Releases](https://github.com/Hegazymohammed/Mownload-Android/releases/latest)**:
   - `…-arm64-v8a.apk` fits almost every phone from 2017 onwards
   - `…-armeabi-v7a.apk` is for older 32-bit phones
2. Open it on your phone. If Android asks, allow **"Install unknown apps"** for your browser or file manager.
3. Needs Android 10 or newer. The first launch takes a few seconds while the engine unpacks.

> Mownload isn't on Google Play, because Play doesn't allow YouTube downloaders.

## Build from source
Needs JDK 17 and the Android SDK (platform 35).
```bash
git clone https://github.com/Hegazymohammed/Mownload-Android.git
cd Mownload-Android
echo sdk.dir=C:\\path\\to\\Android\\Sdk > local.properties
gradlew assembleRelease
```
The APKs are written to `app/build/outputs/apk/release/`. Without a `keystore.properties`, release builds are signed with the debug key.

## Project structure
| File | Purpose |
|---|---|
| `MownloadApp.kt` | Starts and updates the yt-dlp + ffmpeg engine |
| `Engine.kt` | Reads links (video or playlist), lists qualities, builds the yt-dlp command |
| `DownloadManager.kt` | Ordered queue, pause/resume/cancel, saves the list between app runs |
| `DownloadService.kt` | Foreground service and notification for background downloads |
| `Storage.kt` | Moves finished files into `Download/Mownload` (MediaStore) |
| `ui/MainScreen.kt` | Compose UI |

## Legal
For personal and educational use. Only download content you own or have permission to download, and respect each
website's terms and copyright law.
