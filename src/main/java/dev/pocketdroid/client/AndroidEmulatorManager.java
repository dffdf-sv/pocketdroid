package dev.pocketdroid.client;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Locates and launches the official Android SDK emulator installed on the local client PC.
 * The Android OS runs in its own desktop window; it is not bundled inside this mod.
 */
public final class AndroidEmulatorManager {
    private static final Duration LIST_TIMEOUT = Duration.ofSeconds(5);

    private AndroidEmulatorManager() {}

    public record LaunchResult(boolean success, String message, String avdName) {}

    public static Optional<Path> findSdk() {
        String configured = System.getProperty("pocketdroid.androidSdk");
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("ANDROID_SDK_ROOT");
        }
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("ANDROID_HOME");
        }

        List<Path> candidates = new ArrayList<>();
        if (configured != null && !configured.isBlank()) {
            candidates.add(Path.of(configured.trim()));
        }

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path home = Path.of(System.getProperty("user.home", "."));
        if (os.contains("win")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            if (localAppData != null && !localAppData.isBlank()) {
                candidates.add(Path.of(localAppData, "Android", "Sdk"));
            }
            candidates.add(home.resolve("AppData/Local/Android/Sdk"));
        } else if (os.contains("mac")) {
            candidates.add(home.resolve("Library/Android/sdk"));
        } else {
            candidates.add(home.resolve("Android/Sdk"));
        }

        return candidates.stream()
                .filter(Files::isDirectory)
                .filter(path -> findEmulatorExecutable(path).isPresent())
                .findFirst();
    }

    public static List<String> listAvds() throws IOException, InterruptedException {
        Path sdk = findSdk().orElseThrow(() -> new IOException(
                "Android SDK not found. Install Android Studio and set ANDROID_SDK_ROOT."));
        Path emulator = findEmulatorExecutable(sdk).orElseThrow(() -> new IOException(
                "The Android Emulator executable was not found in the SDK."));

        Process process = new ProcessBuilder(emulator.toString(), "-list-avds")
                .redirectErrorStream(true)
                .start();
        boolean finished = process.waitFor(LIST_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("Timed out while checking Android Virtual Devices.");
        }

        String output;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            output = reader.lines().collect(Collectors.joining("\n"));
        }
        if (process.exitValue() != 0) {
            throw new IOException(output.isBlank() ? "Android Emulator could not list virtual devices." : output.trim());
        }
        return output.lines().map(String::trim).filter(line -> !line.isBlank()).toList();
    }

    public static LaunchResult launchConfiguredOrFirstAvd() {
        try {
            Path sdk = findSdk().orElseThrow(() -> new IOException(
                    "Android SDK not found. Install Android Studio, install the Android Emulator, and set ANDROID_SDK_ROOT."));
            Path emulator = findEmulatorExecutable(sdk).orElseThrow(() -> new IOException(
                    "Android Emulator is missing. Install it from Android Studio > SDK Manager > SDK Tools."));
            List<String> avds = listAvds();
            if (avds.isEmpty()) {
                return new LaunchResult(false,
                        "No Android Virtual Device found. Create a phone in Android Studio > Device Manager, then try again.", null);
            }

            String requested = System.getProperty("pocketdroid.androidAvd");
            if (requested == null || requested.isBlank()) {
                requested = System.getenv("POCKETDROID_ANDROID_AVD");
            }
            final String preferred = requested == null ? "" : requested.trim();
            String selected = avds.stream().filter(name -> name.equalsIgnoreCase(preferred)).findFirst()
                    .orElse(avds.get(0));

            new ProcessBuilder(emulator.toString(), "-avd", selected)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            return new LaunchResult(true, "Started the real Android emulator: " + selected + ". It opens in its own desktop window.", selected);
        } catch (IOException exception) {
            return new LaunchResult(false, safeMessage(exception), null);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new LaunchResult(false, "Android emulator detection was interrupted.", null);
        }
    }

    private static Optional<Path> findEmulatorExecutable(Path sdk) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String executable = os.contains("win") ? "emulator.exe" : "emulator";
        Path candidate = sdk.resolve("emulator").resolve(executable);
        return Files.isRegularFile(candidate) ? Optional.of(candidate) : Optional.empty();
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? "Could not start Android Emulator." : message;
    }
}
