[![Build PocketDroid](https://github.com/dffdf-sv/pocketdroid/actions/workflows/build.yml/badge.svg)](https://github.com/dffdf-sv/pocketdroid/actions/workflows/build.yml)

# PocketDroid

A NeoForge mod that adds a craftable phone and can launch the official Android Emulator installed on the local Minecraft client computer.

## Target

- Minecraft Java Edition 1.21.11
- NeoForge 21.11.48
- Java 21
- Gradle 9.2.1

## Features

- Craftable **Android Phone** item (glass pane, iron, redstone and copper).
- Right-click launcher with a phone-style interface.
- Clock app: real-world local clock and Minecraft world time/day.
- Maps app: player coordinates, facing direction and dimension.
- Calculator app: arithmetic, decimals, brackets, modulo, multiplication and division.
- Contacts app: current player profile information.
- Chat shortcut inside Contacts: opens Minecraft chat.
- Settings page with mod/device information and Android SDK detection.
- **Real Android app:** launches an installed Android Virtual Device (AVD) using the official Android SDK Emulator. Android runs as a genuine guest operating system in its own desktop window, so it can run actual Android APKs and apps. The mod does not bundle Android or an emulator image.

## Build

Install a 64-bit Java 21 JDK, then run the included launcher:

```powershell
.\gradlew.bat build
```

On Linux/macOS, run `./gradlew build`. The launcher downloads the pinned Gradle 9.2.1 distribution on its first run and verifies its SHA-256 checksum.

The compiled mod will be in `build/libs/`.

For development, run `.\gradlew.bat runClient` on Windows or `./gradlew runClient` on Linux/macOS.

## Real Android setup

This feature requires the Android SDK and Android Emulator to be installed on the same computer running the Minecraft client. It does not run on the Minecraft dedicated server.

1. Install [Android Studio](https://developer.android.com/studio).
2. In Android Studio, install **Android Emulator** from SDK Manager > SDK Tools.
3. Open Device Manager and create a phone virtual device (AVD), then start Minecraft with this mod.
4. Hold the phone item, open **Android OS**, and press **Start real Android**. The official Android emulator opens in its own desktop window.

The mod checks `ANDROID_SDK_ROOT` and `ANDROID_HOME`, plus the standard SDK install folders. Optional JVM properties can select a non-default SDK or AVD:

```text
-Dpocketdroid.androidSdk="C:\Android\Sdk"
-Dpocketdroid.androidAvd="Pixel_8_API_35"
```

If several AVDs exist, the mod launches the first one reported by the Android SDK unless `pocketdroid.androidAvd` or `POCKETDROID_ANDROID_AVD` selects another. The Android display is a separate desktop window, not streamed into the Minecraft GUI. Embedding live Android video and touch input into the in-game screen would need an additional streaming/decoding layer.

## Install

Copy the built `pocketdroid-1.1.1.jar` into the `mods` folder of a Minecraft 1.21.11 NeoForge installation.

## Notes

The emulator bridge and utility screens run on the Minecraft client; the phone item and recipe are registered on both client and dedicated server. The chat shortcut delegates to Minecraft's own chat screen. The Android guest OS, SDK and installed APKs remain on the player's computer and are not shipped with the mod.
