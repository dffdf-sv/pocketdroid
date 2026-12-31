[![Build PocketDroid](https://github.com/dffdf-sv/pocketdroid/actions/workflows/build.yml/badge.svg)](https://github.com/dffdf-sv/pocketdroid/actions/workflows/build.yml)

# PocketDroid

A NeoForge mod that adds a modern, phone-shaped Android launcher to Minecraft and can start the official Android Emulator installed on the local Minecraft client computer.

## Target

- Minecraft Java Edition 1.21.11
- NeoForge 21.11.48
- Java 21
- Gradle 9.2.1

## Features

- Craftable **Android Phone** item with a handheld phone texture. Right-click to open the phone UI.
- Tall rounded handset frame, metallic side rails, camera cut-out, status indicators, wallpaper, app grid, dock and gesture navigation.
- Clock app with local time and Minecraft world time.
- Maps app with a compass-style view and live player coordinates.
- Calculator with an on-screen keypad.
- Contacts shortcut to Minecraft chat.
- Settings page with Minecraft, NeoForge, Java and Android SDK information.
- **Android Emulator:** starts a genuine Android Virtual Device through the official Android SDK. The Android OS runs in a separate desktop window, not inside the Minecraft screen.
- **Discord:** opens the installed Discord Android app through ADB, or opens Discord Web in the Android browser. Your Discord account, DMs, servers and calls are handled by Discord itself; the mod does not store Discord passwords or tokens.
- **FaceTime:** accepts a FaceTime invitation link and opens it in the Android browser. Android users can join an Apple-created FaceTime link, but cannot create a FaceTime link from Android. Use a current Chrome or Edge browser in the AVD.

## Build

Install a 64-bit Java 21 JDK, then run:
    .\gradlew.bat clean build

On Linux/macOS, run ./gradlew clean build. The compiled mod will be in build/libs/.

For development, run .\gradlew.bat runClient on Windows or ./gradlew runClient on Linux/macOS.

## Android setup

The Android SDK and Android Emulator must be installed on the same computer running the Minecraft client. This is client-side and does not run on a dedicated Minecraft server.

1. Install Android Studio.
2. In Android Studio, install **Android Emulator** and **Android SDK Platform-Tools** from SDK Manager > SDK Tools.
3. In Device Manager, create a phone AVD. A Google Play system image is recommended when you want to install Discord from Play Store.
4. Launch Minecraft with PocketDroid, right-click the phone and open **Android**.
5. Select **Start Android emulator**. Wait for Android to finish booting before using the Discord or FaceTime actions.
6. Install Discord in the AVD, then use the Discord app button. Alternatively, open Discord Web in the AVD browser and sign in there.

PocketDroid checks ANDROID_SDK_ROOT and ANDROID_HOME, plus the standard SDK install folders. Optional JVM properties can select a non-default SDK or AVD:

    -Dpocketdroid.androidSdk="C:\Android\Sdk"
    -Dpocketdroid.androidAvd="Pixel_8_API_35"

## FaceTime on Android

FaceTime is not a native Android app. An Apple user must create a FaceTime link and send it to you. Paste that link into the FaceTime page in PocketDroid, then choose **Join FaceTime call**. Android opens the invitation in the AVD browser; allow camera and microphone access when prompted and wait for the host to admit you. Apple documents this browser-based joining flow at https://support.apple.com/en-gb/109364.

## Install

Copy pocketdroid-1.2.0.jar from build/libs/ into the mods folder of a Minecraft 1.21.11 NeoForge installation.

## Privacy and limitations

- Discord sign-in and messages stay inside Discord. PocketDroid does not ask for or save Discord credentials, user tokens or bot tokens.
- FaceTime web calls require an invitation created by an Apple device and an Android browser with camera/microphone permissions.
- The Android guest OS, SDK, AVD and installed APKs remain on the player's computer and are not shipped with the mod.
- The Android emulator opens in a separate desktop window. The phone-shaped Minecraft screen is the launcher and control panel; it does not currently stream the live Android framebuffer into the Minecraft GUI.
