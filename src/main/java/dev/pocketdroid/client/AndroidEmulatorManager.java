package dev.pocketdroid.client;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/** Locates the local Android SDK and controls an Android Virtual Device through adb. */
public final class AndroidEmulatorManager {
    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(12);

    private AndroidEmulatorManager() {}

    public record LaunchResult(boolean success, String message, String avdName) {}

    public static Optional<Path> findSdk() {
        String configured = System.getProperty("pocketdroid.androidSdk");
        if (configured == null || configured.isBlank()) configured = System.getenv("ANDROID_SDK_ROOT");
        if (configured == null || configured.isBlank()) configured = System.getenv("ANDROID_HOME");

        List<Path> candidates = new ArrayList<>();
        if (configured != null && !configured.isBlank()) candidates.add(Path.of(configured.trim()));
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path home = Path.of(System.getProperty("user.home", "."));
        if (os.contains("win")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            if (localAppData != null && !localAppData.isBlank()) candidates.add(Path.of(localAppData, "Android", "Sdk"));
            candidates.add(home.resolve("AppData/Local/Android/Sdk"));
        } else if (os.contains("mac")) candidates.add(home.resolve("Library/Android/sdk"));
        else candidates.add(home.resolve("Android/Sdk"));

        return candidates.stream().filter(Files::isDirectory)
                .filter(path -> findEmulatorExecutable(path).isPresent()).findFirst();
    }

    public static List<String> listAvds() throws IOException, InterruptedException {
        Path sdk = findSdk().orElseThrow(() -> new IOException("Android SDK not found. Install Android Studio and set ANDROID_SDK_ROOT."));
        Path emulator = findEmulatorExecutable(sdk).orElseThrow(() -> new IOException("The Android Emulator executable was not found in the SDK."));
        CommandResult result = run(List.of(emulator.toString(), "-list-avds"), Duration.ofSeconds(8));
        if (result.exitCode() != 0) {
            throw new IOException(result.output().isBlank()
                    ? "Android Emulator could not list virtual devices." : result.output().trim());
        }
        return result.output().lines().map(String::trim).filter(line -> !line.isBlank()).toList();
    }

    public static LaunchResult launchConfiguredOrFirstAvd() {
        try {
            Path sdk = findSdk().orElseThrow(() -> new IOException("Android SDK not found. Install Android Studio and set ANDROID_SDK_ROOT."));
            Path emulator = findEmulatorExecutable(sdk).orElseThrow(() -> new IOException("Android Emulator is missing. Install it in Android Studio > SDK Manager > SDK Tools."));
            List<String> avds = listAvds();
            if (avds.isEmpty()) {
                return new LaunchResult(false, "No Android virtual device found. Create a phone in Android Studio > Device Manager.", null);
            }

            String requested = System.getProperty("pocketdroid.androidAvd");
            if (requested == null || requested.isBlank()) requested = System.getenv("POCKETDROID_ANDROID_AVD");
            String preferred = requested == null ? "" : requested.trim();
            String selected = avds.stream().filter(name -> name.equalsIgnoreCase(preferred))
                    .findFirst().orElse(avds.get(0));

            new ProcessBuilder(emulator.toString(), "-avd", selected)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            return new LaunchResult(true,
                    "Started Android " + selected + ". The real Android screen opens in a desktop window; wait for it to finish booting, then open Discord or FaceTime.",
                    selected);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new LaunchResult(false, "Android emulator detection was interrupted.", null);
        } catch (IOException exception) {
            return new LaunchResult(false, safeMessage(exception), null);
        }
    }

    public static LaunchResult launchInstalledAndroidApp(String packageName) {
        if (packageName == null || !packageName.matches("[A-Za-z0-9_.]+")) {
            return new LaunchResult(false, "Invalid Android package name.", null);
        }
        try {
            Path adb = findAdbExecutable();
            String device = findRunningEmulator(adb);
            if (device == null) {
                return new LaunchResult(false, "Start Android Emulator first, wait for it to boot, then try again.", null);
            }
            CommandResult result = run(List.of(adb.toString(), "-s", device, "shell", "monkey", "-p", packageName, "1"), COMMAND_TIMEOUT);
            String output = result.output().trim();
            if (result.exitCode() != 0 || output.toLowerCase(Locale.ROOT).contains("no activities found")) {
                return new LaunchResult(false,
                        "Discord is not installed in this Android virtual device. Install it from Google Play or use Open Discord in Android browser.",
                        device);
            }
            return new LaunchResult(true, "Opened the installed app on " + device + ".", device);
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
            return new LaunchResult(false, safeMessage(exception), null);
        }
    }

    public static LaunchResult openUrlInAndroidBrowser(String url) {
        try {
            if (url == null || url.isBlank()) {
                return new LaunchResult(false, "Enter a FaceTime invitation link first.", null);
            }
            URI uri = URI.create(url.trim());
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
                    || !(host.equalsIgnoreCase("discord.com") || host.endsWith(".discord.com")
                    || host.equalsIgnoreCase("discord.gg") || host.equalsIgnoreCase("facetime.apple.com"))) {
                return new LaunchResult(false,
                        "Only https://discord.com, discord.gg or https://facetime.apple.com links are allowed.", null);
            }

            Path adb = findAdbExecutable();
            String device = findRunningEmulator(adb);
            if (device == null) {
                return new LaunchResult(false, "Start Android Emulator first, wait for it to boot, then try again.", null);
            }
            CommandResult result = run(List.of(adb.toString(), "-s", device, "shell", "am", "start", "-a",
                    "android.intent.action.VIEW", "-d", uri.toString()), COMMAND_TIMEOUT);
            if (result.exitCode() != 0) {
                return new LaunchResult(false,
                        result.output().isBlank() ? "Android could not open that link." : result.output().trim(), device);
            }
            return new LaunchResult(true, "Opened the link in the Android browser on " + device + ".", device);
        } catch (IllegalArgumentException exception) {
            return new LaunchResult(false, "That does not look like a valid web link.", null);
        } catch (IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
            return new LaunchResult(false, safeMessage(exception), null);
        }
    }

    private static String findRunningEmulator(Path adb) throws IOException, InterruptedException {
        CommandResult result = run(List.of(adb.toString(), "devices"), Duration.ofSeconds(8));
        if (result.exitCode() != 0) {
            throw new IOException("ADB could not list connected devices: " + result.output().trim());
        }
        return result.output().lines().map(String::trim)
                .map(line -> line.split("\\s+"))
                .filter(parts -> parts.length >= 2 && parts[0].startsWith("emulator-") && parts[1].equals("device"))
                .map(parts -> parts[0]).findFirst().orElse(null);
    }

    private static Path findAdbExecutable() throws IOException {
        Path sdk = findSdk().orElseThrow(() -> new IOException("Android SDK not found. Install Android Studio and set ANDROID_SDK_ROOT."));
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path adb = sdk.resolve("platform-tools").resolve(os.contains("win") ? "adb.exe" : "adb");
        if (!Files.isRegularFile(adb)) {
            throw new IOException("ADB is missing. Install Android SDK Platform-Tools in Android Studio > SDK Manager.");
        }
        return adb;
    }

    private static Optional<Path> findEmulatorExecutable(Path sdk) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path candidate = sdk.resolve("emulator").resolve(os.contains("win") ? "emulator.exe" : "emulator");
        return Files.isRegularFile(candidate) ? Optional.of(candidate) : Optional.empty();
    }

    private static CommandResult run(List<String> command, Duration timeout) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("Timed out while running Android SDK command.");
        }
        String output;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            output = reader.lines().collect(Collectors.joining("\n"));
        }
        return new CommandResult(process.exitValue(), output);
    }

    private record CommandResult(int exitCode, String output) {}

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank()
                ? "Could not communicate with Android Emulator." : message;
    }
}