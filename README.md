# ZYVEX

ZYVEX is an Android Home app with a customizable dashboard, app drawer, native widgets, and local app management. The pilot targets the Samsung Galaxy S25 FE and supports Android 9 and newer.

## Run it

Open this folder in Android Studio with Android SDK 35 and Gradle 8.13. Use JDK 17 or 21 for Gradle. Select a phone or emulator and run the app module. To build from a terminal, use `./gradlew :app:assembleDebug` or `.\gradlew.bat :app:assembleDebug` in PowerShell on Windows.

On the phone, open **ZYVEX → Settings → Home Screen → Default Home app** and select ZYVEX. Select One UI Home from Android's default-app settings to switch back.

- Press and hold a drawer app to pin it, set a favorite, hide it, customize its icon, or view Android app info.
- Press and hold a home icon and select it to enter selection mode. Tap additional icons to select them, then drag a selected icon or open **Arrange**.
- Use **Edit layout → Add widget** to add an Android widget. Use the widget's **Edit** label to move, resize, or configure it.
- To try a Samsung lock-screen widget, open **Good Lock → LockStar**, edit the lock screen, and choose a ZYVEX widget if it appears. Test Always On Display separately on the phone.
- The launcher and text search work offline. The optional weather widget asks for coordinates and uses [Open-Meteo](https://open-meteo.com/en/docs). Calendar, contacts, and media information depend on Android permission or access settings.

## Verify on a phone

After selecting ZYVEX as the default Home app, open another app and press Android’s Home button. Confirm it returns to ZYVEX. Open the drawer, try finding and launching an installed app, then press Home again. Switch the default Home app back to One UI Home and repeat the Home-button check to verify the fallback.

For Samsung widget testing, record the phone model, Android and One UI versions, and whether the widget appears in LockStar and Always On Display separately.

## Updates

Open **Settings → Updates** to enable silent daily checks and downloads on unmetered networks. You can also check and download manually. Open this page and tap **Install downloaded update** when you want Android to start installation.

The source repository is private. To connect from the phone, create a fine-grained GitHub personal access token limited to `unidentified24/Zyvex-Launcher` with read-only **Contents** permission. Enter it in **Connect private GitHub repository**. ZYVEX encrypts it with Android Keystore. Release tokens and signing keys belong outside Git.

To publish a new update, increment Android's version code and version name, sign the APK with the same key as the installed build, and attach `ZYVEX-<version>.apk` to a full GitHub release tagged `v<version>`. The updater validates the package, signer, version, download size, and GitHub's asset digest when available.

## Pilot scope

Home pages, configurable grid and dock, widget hosting, seven ZYVEX widget providers, app search and organization, theme presets, gestures, APK inspection and Android's installation flow, and local backup/restore are implemented.

Freeform grid positioning, portable native widget instances, and hardware profiling are outstanding. Local-file search indexes names in a folder you select. App shortcuts appear in the long-press menu when the selected Android Home app has shortcut access. Widget defaults travel in backups. Custom icon images and system wallpaper files stay on the device where they were applied. LockStar and Always On Display compatibility require on-device verification.
