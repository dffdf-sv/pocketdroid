[![Build PocketDroid](https://github.com/dffdf-sv/pocketdroid/actions/workflows/build.yml/badge.svg)](https://github.com/dffdf-sv/pocketdroid/actions/workflows/build.yml)

# PocketDroid

PocketDroid adds a realistic handset to Minecraft and displays a live mirror of a background Android VM inside the phone screen.

## Target

- Minecraft Java 1.21.11
- NeoForge 21.11.48
- Java 21

## PocketDroid VM engine

PocketDroid includes its own lightweight VM supervisor and VNC/RFB mirror implementation. It manages a QEMU Android guest, stores its virtual disk outside Minecraft worlds, and draws the guest framebuffer directly into the Minecraft handset. It does not open a separate emulator window and does not automatically launch an app: after setup, the mirrored device stays on its Android launcher/home screen.

The engine configures:
- **1,024 MB guest RAM** (-m 1024).
- Two virtual CPU cores.
- Headless QEMU display, exposed only to localhost through VNC.
- A dynamically allocated **16 TB qcow2 virtual disk**. It grows as Android writes data instead of reserving 16 TB immediately.
- Persistent app installs, files and Android settings stored outside the Minecraft world in the user's .pocketdroid folder.

This is a custom PocketDroid management/capture/render engine built over QEMU, not a CPU emulator rewritten from scratch. QEMU and a compatible Android x86_64 ISO are separate prerequisites. The guest is configured for 1 GB RAM; QEMU and host operating-system overhead mean total host RAM usage can exceed 1 GB.

## One-time setup

1. Install 64-bit QEMU including qemu-system-x86_64 and qemu-img. Add the QEMU folder to PATH.
2. Download an Android x86_64 installer ISO, such as an Android-x86 or Bliss OS x86_64 build. Google Play support depends on the image you choose.
3. Put the ISO at ~/.pocketdroid/android-x86.iso (Windows: %USERPROFILE%\.pocketdroid\android-x86.iso).
4. Start Minecraft and open the PocketDroid phone.
5. Select **Install Android from ISO**. The first run creates a sparse qcow2 disk and boots the installer into the Minecraft mirror.
6. Use the mouse and keyboard in the mirrored phone to install Android onto the virtual hard disk. Shut down/restart the guest after installation.
7. Select **Boot installed Android** on later launches. The VM stays running in the background when the Minecraft phone screen is closed. Press **F12** while viewing the phone to stop the VM.

The engine creates ~/.pocketdroid/pocketdroid.properties on first start. Edit it to set custom paths:

~~~properties
qemuPath=
isoPath=C:/Users/you/.pocketdroid/android-x86.iso
diskPath=C:/Users/you/.pocketdroid/android-data.qcow2
diskSize=16T
~~~

The VNC and QMP endpoints bind to 127.0.0.1 only; they are not exposed to your LAN or the internet. QEMU uses hardware acceleration when available (WHPX on Windows, KVM on Linux, HVF on macOS) and falls back to TCG if unavailable.

## Mirroring and interaction

- The Minecraft handset shows the Android guest framebuffer, not a replacement mock-up.
- Mouse clicks and typed keyboard characters are forwarded to the guest using the local VNC connection.
- Android remains on its own launcher/home screen unless you open something yourself inside the mirrored screen.
- Closing the Minecraft phone screen does not stop QEMU. Use F12 from the mirror view to stop it. PocketDroid sends an ACPI/QMP shutdown request first, then uses a forced stop only if the guest does not exit.
- Installed APKs and files are stored on the background qcow2 disk, not in a Minecraft world or in the mod JAR.

## Storage and memory limits

The 16 TB figure is the virtual disk's maximum capacity, not preallocated or guaranteed physical capacity. The qcow2 file grows as Android writes data, so Minecraft worlds and Minecraft save files do not limit Android storage. Actual storage is limited by free space on the host drive. The 1,024 MB setting caps configured Android guest RAM; QEMU and host operating-system overhead mean total host memory use can exceed 1 GB.

## Discord and FaceTime

Install Android apps inside the guest OS yourself. Discord can then run as a real Android app in the mirrored Android session. FaceTime is not a native Android app; Android can join an Apple-created FaceTime invitation using a supported browser, depending on the Android image/browser version and permissions.

## Build

Install a 64-bit Java 21 JDK, then run:

~~~powershell
.\gradlew.bat clean build
~~~

The compiled mod is in build/libs/pocketdroid-1.3.0.jar.
