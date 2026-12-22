# Car Launcher

A simple home screen for an Android head unit (designed for a 2000x1200 T20). Your own photos fill the
background, with YouTube Music controls on the left, the clock on the right and your apps along the bottom.

## Photo setup (OneDrive)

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

Photos are found in the chosen folder and every subfolder. Up to 300 random ones (500 MB) are kept on the unit so they
show without internet. If there are more, up to 30 picks older than a week are swapped for others at each sync, every
6 hours while there is a connection.

## Install

1. Copy the APK to a USB stick, open it on the head unit and allow installing unknown apps.
2. Open **Car Launcher > All apps > Settings** (the sliders icon):
   - **Import from file**, or type the client ID
   - **Sign in to OneDrive**, then enter the code shown on your phone
   - Open your photo folder and tap **Use this folder**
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
./gradlew test lint assembleRelease
```

The APK is written to `app/build/outputs/apk/release/`. Test screenshots go to `app/build/screenshots/`.

Android only installs an update over the existing app if both were signed with the same key. This build uses the
key in `~/.android/debug.keystore`, which differs per computer.
