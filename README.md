# PocketDroid

PocketDroid adds a realistic handset to Minecraft and displays a live mirror of a background Android VM inside the phone screen.

## Target

- Minecraft Java 1.21.11
- NeoForge 21.11.48
- Java 21

## Windows compatibility

PocketDroid Setup targets Windows 11 Home and Windows 11 Pro. It uses QEMU plus Windows PowerShell and the built-in VHDX storage cmdlets; it does not require the Hyper-V management role. QEMU can use available host acceleration and falls back to software emulation when it is unavailable.

## Windows setup app

The PocketDroid Setup companion app automates the Windows preparation steps:

1. Detects QEMU and qemu-img.
2. Installs QEMU through winget when available, or downloads and SHA-512 verifies the official Windows installer when winget is missing.
3. Lets you browse for an Android x86_64 ISO or download one from a direct HTTPS ISO URL.
4. Checks free storage on the selected data drive.
5. Creates the sparse qcow2 disk only if it does not already exist.
6. Writes the PocketDroid configuration file in the exact location used by the mod.
7. Preserves an existing Android data disk instead of overwriting it.

Download the PocketDroid-Setup-Windows-x64 artifact from the Build PocketDroid Setup App workflow. Extract the ZIP and run PocketDroid-Setup.exe. It includes its own Java runtime and does not need a separate Java installation.

No Android Studio, Android SDK, or AVD is needed. PocketDroid uses its own QEMU-based VM engine and displays Android directly inside the Minecraft handset.

The setup app stores the configuration at:

    %USERPROFILE%\.pocketdroid\pocketdroid.properties

By default, the Android ISO and disk are kept in:

    %USERPROFILE%\.pocketdroid\

The app can put the large Android data disk in another folder/drive; the configuration remains in the default PocketDroid folder so the mod can find it.

## How much storage?

Recommended starting point: a 64 GB virtual disk and at least 20 GB free on the PC before setup.

- Android-x86's currently listed 9.0-r2 ISO is about 966 MB. Some Android PC images are larger. Bliss OS's current file listing shows a 2.4 GB ZIP package, not a directly bootable ISO; its download page currently says it has no new official ISO.
- Keep roughly 2–4 GB available for the installer image and QEMU downloads/install files. This is a planning estimate; exact download and installed sizes vary.
- The Android guest disk defaults to 64 GB maximum capacity. Choose 32 GB for a small/basic install, 128 GB for more apps, or 256 GB for a large app and file collection.
- The qcow2 disk is sparse: it grows as Android writes data and does not reserve the whole 64 GB at creation. Actual host storage use depends on Android, installed apps, downloads and files.
- The 64 GB is a virtual maximum, not extra physical storage. Android can use only as much space as the host drive actually has available. It is not literally unlimited.
- Keep more free space than the guest disk currently uses; a nearly full Windows drive can cause Android to fail writes.

The 1,024 MB setting limits configured Android guest RAM. QEMU and Windows use additional host memory, so total PC memory usage is higher than 1 GB.

## PocketDroid VM engine

PocketDroid includes a lightweight VM supervisor and VNC/RFB mirror implementation. It manages a QEMU Android guest, stores its virtual disk outside Minecraft worlds, and draws the guest framebuffer directly into the Minecraft handset. It does not open a separate emulator window and does not automatically launch an app: after setup, the mirrored device stays on its Android launcher/home screen.

The engine configures:
- A portrait 480×854 virtual monitor advertised through QEMU VGA EDID, allowing Android to select a native portrait mode. The VNC mirror reads and decodes QEMU's advertised RGB pixel format instead of assuming channel order.
- 1,024 MB guest RAM.
- Two virtual CPU cores.
- Headless QEMU display, exposed only to localhost through VNC.
- A dynamically allocated 64 GB qcow2 virtual disk by default.
- Persistent app installs, files and Android settings outside Minecraft saves.

This is a custom PocketDroid management/capture/render engine built over QEMU, not a CPU emulator rewritten from scratch. QEMU and a compatible Android x86_64 ISO are separate prerequisites.

## Install Android

1. Run PocketDroid-Setup.exe.
2. Install QEMU if the setup app says it is missing.
3. Select an Android x86_64 ISO (not a ZIP archive).
4. Choose a data folder and the desired virtual disk limit. 64 GB is recommended.
5. Click Prepare Android VM.
6. Start Minecraft 1.21.11 with NeoForge 21.11.48 and PocketDroid 1.3.5.
7. Press P (default key; configurable in Options → Controls → Miscellaneous) to open the phone. Right-clicking the held phone remains an alternative. Open the Android page and select Install Android from ISO. Android then boots in the PocketDroid mirror inside Minecraft.
8. Complete Android installation in the live mirrored screen, then shut down the guest from Android.
9. On later launches choose Boot installed Android from the PocketDroid Android page. The VM runs inside this mod; it does not launch Android Studio or a separate emulator window. Installed apps and files remain on the background data disk.

The QEMU VNC and QMP endpoints bind to 127.0.0.1 only; they are not exposed to your LAN or the internet. QEMU uses host acceleration where available and falls back to software emulation if it is not.

## Mirroring and interaction

- The Minecraft handset shows the Android guest framebuffer from PocketDroid's own QEMU VM. QEMU advertises a 480×854 portrait display mode to Android. The handset keeps its portrait aspect ratio, shrinks to fit small windows, and never enlarges beyond native UI size. The Android framebuffer is fitted without stretching or cropping.
- Mouse input is mapped to the full Android framebuffer and delivered through QEMU's absolute-coordinate USB tablet. PocketDroid configures Android to classify that device as a touchscreen, so clicks act like finger taps and held movement acts like a finger drag. Typed keyboard characters are forwarded through the local VNC connection. The captured texture uses a nearest-neighbour GPU sampler to keep pixels crisp instead of applying blur. VNC RGB channels are decoded from the server's actual pixel-format declaration to avoid colour-channel errors.
- Android remains on its own launcher/home screen unless you open something yourself inside the mirrored screen.
- Closing the Minecraft phone screen does not stop QEMU. Use F12 from the mirror view to stop it. PocketDroid sends an ACPI/QMP shutdown request first, then uses a forced stop only if the guest does not exit.
- Installed APKs and files are stored on the background qcow2 disk, not in a Minecraft world or in the mod JAR.

## Discord and FaceTime

Install Android apps inside the guest OS yourself. Discord can then run as a real Android app in the mirrored Android session. FaceTime is not a native Android app; Android can join an Apple-created FaceTime invitation using a supported browser, depending on the Android image/browser version and permissions.

## Build the mod

Install a 64-bit Java 21 JDK, then run:

~~~powershell
.\gradlew.bat clean build
~~~

The mod JAR is in build/libs/pocketdroid-1.3.5.jar.

## Build the setup app

~~~powershell
.\gradlew.bat setupJar
~~~

The setup app JAR is in build/setup-libs/. GitHub Actions packages a self-contained Windows app-image ZIP.
