# Telegram Music Tracker

<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png" width="96" alt="Telegram Music Tracker icon">
</p>

**Telegram Music Tracker** is a lightweight Android app that tracks songs played inside the official Telegram Android app.

It works by reading Android's media notification and media-session data. It does **not** log in to Telegram, does **not** use the Telegram API, and does **not** send data anywhere.

---

## Features

- Tracks music played inside the official Telegram Android app
- Reads song metadata from Android media notifications:
  - title
  - artist
  - album
  - duration
  - playback state
  - playback position
- Shows a clean ranked table of most-played songs
- Supports time filters:
  - Last Week
  - Last Month
  - Last Year
  - All Time
- Sorts tracks from most played to least played
- Stores play history locally using SQLite
- Supports Unicode, special characters, non-English titles, and nullable metadata
- Has a dark UI inspired by Telegram/music-player aesthetics
- Includes adjustable font size from the gear/settings button
- Includes a confirmation dialog before clearing history
- Uses a custom launcher icon / adaptive icon
- Designed to be buildable without Android Studio

---

## What it does not use

This app does **not** use:

- TDLib
- Telegram API
- Telegram bots
- Telegram account login
- Accessibility Service
- Internet access
- A foreground service
- Any external server

---

## How it works

The app uses Android's media notification system.

When Telegram plays a song, Android exposes media-session metadata such as title, artist, album, playback state, and playback position. Telegram Music Tracker listens to those media-session changes and stores listening sessions locally.

Internally it uses:

- `NotificationListenerService`
- `MediaController.Callback`
- `SQLiteOpenHelper`
- a lightweight sampler that only runs while Telegram is actively playing music

The sampler is not constantly running in the background. It is only active when Telegram playback is detected.

---

## Permission

The app requires **Notification Access**.

On first launch, if permission is not enabled, the app asks the user to open Android's Notification Access settings.

Enable it here:

```text
Android Settings → Notifications → Notification Access → Telegram Music Tracker → Allow
```

This permission is needed so the app can read Telegram's media notification.

---

## Privacy

Telegram Music Tracker works locally on the device.

It does not use the Telegram API, TDLib, bots, or account login.

It does not request Internet permission.

It only asks for Android Notification Access so it can read Telegram's media notification and media-session metadata, such as title, artist, album, playback state, and playback position.

Listening history is stored locally in the app's private SQLite database on the user's phone.

No data is sent to any server.

You can verify that the app does not request Internet permission:

```bash
grep -R "android.permission.INTERNET" app/src/main/AndroidManifest.xml || echo "No INTERNET permission"
```

---

## Play-count logic

A listen session is created when Telegram starts playing a track.

The app stores listen sessions longer than 2 seconds.

A session is counted as a play if the user actively listens long enough.

Current logic:

```text
counted = listened time >= threshold
```

The threshold is computed as:

```text
unknown duration: 30 seconds
known duration: min(30 seconds, max(10 seconds, 50% of duration))
```

A track is marked as completed only if:

```text
playback reached at least 80% of the track
AND
the user listened long enough to pass the play threshold
```

This prevents fake completions caused by skipping near the end of a song.

---

## Data stored

For each track, the app stores:

- title
- artist
- album
- duration
- Telegram package name
- first seen time
- last seen time
- stable track key

For each listening session, it stores:

- started time
- ended time
- active listened milliseconds
- start playback position
- end playback position
- maximum playback position
- duration
- counted or not counted
- completed or not completed
- close reason

---

## Null and special-character handling

Title, artist, and album are stored as nullable UTF-8 strings in SQLite.

Track identity is computed from a SHA-256 hash of normalized metadata:

```text
package name + title + artist + album + duration
```

Normalization:

- keeps Unicode
- keeps special characters
- trims/collapses whitespace
- lowercases using `Locale.ROOT`
- uses a sentinel for null values

So non-English names, punctuation, emoji, and null fields are supported.

---

## UI

The app shows a ranked table of top tracks.

Columns:

```text
# | Title | Artist | Album | Play
```

Available filters:

```text
Last Week | Last Month | Last Year | All Time
```

The gear button opens app settings, currently used to change font size.

The **Clear History** button deletes local listening history after asking for confirmation.

---

## Build on a low-RAM laptop

This project can be built without Android Studio.

Make sure Android SDK command-line tools are installed and active:

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$HOME/opt/gradle-8.11.1/bin:$PATH"
```

Build debug APK:

```bash
GRADLE_OPTS="-Xmx768m -Dorg.gradle.daemon=false" \
gradle --no-daemon --max-workers=1 assembleDebug
```

Install debug APK:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Watch logs:

```bash
adb logcat -s TgMusicTracker
```

---

## Build release APK

Create a signing key:

```bash
mkdir -p ~/android-keys

keytool -genkeypair -v \
  -keystore ~/android-keys/telegram-music-tracker.jks \
  -alias telegram_music_tracker \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000
```

Build unsigned release APK:

```bash
GRADLE_OPTS="-Xmx768m -Dorg.gradle.daemon=false" \
gradle --no-daemon --max-workers=1 assembleRelease
```

Align and sign:

```bash
mkdir -p release

BT="$ANDROID_HOME/build-tools/35.0.0"

"$BT/zipalign" -p -f 4 \
  app/build/outputs/apk/release/app-release-unsigned.apk \
  release/telegram-music-tracker-v1.0-aligned.apk

"$BT/apksigner" sign \
  --ks ~/android-keys/telegram-music-tracker.jks \
  --ks-key-alias telegram_music_tracker \
  --out release/telegram-music-tracker-v1.0.apk \
  release/telegram-music-tracker-v1.0-aligned.apk
```

Verify:

```bash
"$BT/apksigner" verify --verbose --print-certs \
  release/telegram-music-tracker-v1.0.apk
```

The shareable APK is:

```text
release/telegram-music-tracker-v1.0.apk
```

Do **not** upload your `.jks` signing key to GitHub.

---

## Export database from debug build

After collecting some plays:

```bash
adb shell run-as com.saji.telegrammusictracker ls databases
adb exec-out run-as com.saji.telegrammusictracker cat databases/music_tracker.db > music_tracker.db
```

Then inspect locally:

```bash
sqlite3 music_tracker.db
```

Useful queries:

```sql
SELECT title, artist, album, duration_ms FROM tracks;
```

```sql
SELECT
  tracks.title,
  tracks.artist,
  datetime(listen_sessions.started_at_ms / 1000, 'unixepoch', 'localtime') AS started_at,
  datetime(listen_sessions.ended_at_ms / 1000, 'unixepoch', 'localtime') AS ended_at,
  ROUND(listen_sessions.listened_ms / 1000.0, 1) AS listened_seconds,
  ROUND(listen_sessions.max_position_ms / 1000.0, 1) AS max_position_seconds,
  listen_sessions.counted,
  listen_sessions.completed,
  listen_sessions.close_reason
FROM listen_sessions
JOIN tracks ON tracks.id = listen_sessions.track_id
ORDER BY listen_sessions.started_at_ms DESC;
```

```sql
SELECT
  tracks.title,
  tracks.artist,
  tracks.album,
  COUNT(CASE WHEN listen_sessions.counted = 1 THEN 1 END) AS play_count,
  ROUND(SUM(listen_sessions.listened_ms) / 1000.0, 1) AS total_seconds
FROM tracks
LEFT JOIN listen_sessions ON listen_sessions.track_id = tracks.id
GROUP BY tracks.id
ORDER BY play_count DESC, total_seconds DESC;
```

---

## Project structure

```text
app/
  src/main/
    AndroidManifest.xml
    java/com/saji/telegrammusictracker/
      MainActivity.java
      TelegramMusicListenerService.java
      PlaybackTracker.java
      MusicDb.java
      TrackInfo.java
    res/
      mipmap-*/
      mipmap-anydpi-v26/
      values/
build.gradle
settings.gradle
gradle.properties
README.md
```

---

## Recommended `.gitignore`

```gitignore
# Android / Gradle generated files
.gradle/
build/
app/build/

# APK outputs
*.apk
*.aab

# Signing keys and private config
*.jks
*.keystore
keystore.properties
local.properties

# Database exports
*.db
*.sqlite
*.sqlite3

# Editor temp files
*.swp
*.swo
*~
.DS_Store
```

---

## Notes

Telegram Music Tracker depends on Telegram exposing media-session metadata through Android. This worked during testing with the official Telegram Android app, but behavior may vary across Telegram versions, Android versions, or device vendors.

The app is designed for transparency: the source code is small, local-only, and does not include networking.