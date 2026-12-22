# Car Launcher

A simple home screen for an Android head unit (designed for a 2000x1200 T20). Your own photos fill the
background, with YouTube Music controls on the left, the clock on the right and your apps along the bottom.

## Photo setup

1. Put photos in a Google Drive folder and share it as **Anyone with the link: Viewer**.
   Anyone who has the link can see them. Subfolders are ignored.
2. In [Google Cloud Console](https://console.cloud.google.com/), create a project, enable the **Google Drive API**,
   then create an **API key** and restrict it to the Drive API.
3. To avoid typing on the head unit, save a text file on a USB stick with the folder link on one line and the
   API key on the next. Delete it afterwards.

The newest 300 photos (up to 500 MB) are kept on the unit, so they show without internet. They sync every 6 hours
while there is a connection.

## Install

1. Copy the APK to a USB stick, open it on the head unit and allow installing unknown apps.
2. Open **Car Launcher > All apps > Settings** (the sliders icon):
   - **Import from file**, or type the link and key, then **Save and sync**
   - **Set as home screen**
   - **Allow song info**, then switch on Car Launcher

If the unit hides the notification access screen, grant it from a computer:

```bash
adb shell cmd notification allow_listener com.sergiuvoloc.carlauncher/com.sergiuvoloc.carlauncher.media.MediaListener
```

## Use

- Hold a dock icon to change it. Hold an app in **All apps** for its system info page.
- Play resumes the last YouTube Music queue. To play offline, that queue must be downloaded in YouTube Music.
  If it doesn't start within 5 seconds, YouTube Music opens instead.

## Build

Needs JDK 17+ and the Android SDK (platform 36).

```bash
./gradlew test lint assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. Test screenshots go to `app/build/screenshots/`.

Android only installs an update over the existing app if both were signed with the same key. Debug builds use the
key in `~/.android/debug.keystore`, which differs per computer.
