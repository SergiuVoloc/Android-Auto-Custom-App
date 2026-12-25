# Car Launcher

A simple home screen for an Android head unit (designed for a 2000x1200 T20). Your own photos fill the
background, with YouTube Music controls on the left, the clock on the right and your apps along the bottom.

## Photo setup

Choose one source in Settings.

### Google Drive (default)

1. Put photos in a Google Drive folder, with subfolders if you like, and share it as **Anyone with the link: Viewer**.
   Anyone who has the link can see them.
2. In [Google Cloud Console](https://console.cloud.google.com/), create a project, enable the **Google Drive API**,
   then create an **API key** and restrict it to the Drive API.
3. To avoid typing on the head unit, save a text file on a USB stick with the folder link on one line and the API key
   on the next. Delete it afterwards.

### OneDrive

The app needs its own Microsoft app ID, created once on a computer. The ID is not a secret.

1. Sign in to the [Microsoft Entra admin center](https://entra.microsoft.com/) and open **App registrations > New registration**.
   If a personal account is told it has no directory, create a free [Azure account](https://azure.microsoft.com/free/) first.
2. Under supported account types choose **Any Entra ID directory + personal Microsoft accounts**, then register.
3. Open **Authentication** and turn on **Allow public client flows**.
4. Copy the **Application (client) ID** from the overview page. To avoid typing it on the head unit, save it in a text
   file on a USB stick.

The app asks only to read your files. Microsoft has no narrower permission for a single folder, so the sign-in can read
your whole OneDrive, although the app only opens folders you browse to or choose. If the unit is stolen or sold, remove
the app's access at [account.microsoft.com](https://account.microsoft.com/privacy/app-access) (personal accounts). Work
accounts may need an administrator to approve the app.

### What is stored

Photos are found in the chosen folder and every subfolder. Up to 300 random ones (500 MB) are kept on the unit so they
show without internet. If there are more, up to 30 picks older than a week are swapped for others at each sync, every
6 hours while there is a connection.

## Install

1. Copy the APK to a USB stick, open it on the head unit and allow installing unknown apps.
2. Open **Car Launcher > All apps > Settings** (the sliders icon):
   - Google Drive: **Import from file**, or type the folder link and API key, then **Sync now**
   - OneDrive: import or type the client ID, tap **Sign in to OneDrive**, enter the code on another device, then open
     your photo folder and tap **Use this folder**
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

## Maps + Music

The **Maps + Music** icon in **All apps** opens Google Maps and YouTube Music side by side. Hold a dock slot to put it
there. The first tap asks you to switch on its accessibility service, which is what lets it split the screen and drag
the divider. Android picks the nearest size it allows to 70/30, usually about 67/33; some units only allow 50/50.

If the unit hides the accessibility settings, switch it on from a computer. This replaces any other accessibility
service that is on:

```bash
adb shell settings put secure enabled_accessibility_services com.sergiuvoloc.carlauncher/com.sergiuvoloc.carlauncher.split.SplitScreenService
```

```bash
adb shell settings put secure accessibility_enabled 1
```

## Build

Needs JDK 17+ and the Android SDK (platform 36).

```bash
./gradlew test lint assembleRelease
```

The APK is written to `app/build/outputs/apk/release/`. Test screenshots go to `app/build/screenshots/`.

Android only installs an update over the existing app if both were signed with the same key. This build uses the
key in `~/.android/debug.keystore`, which differs per computer.
