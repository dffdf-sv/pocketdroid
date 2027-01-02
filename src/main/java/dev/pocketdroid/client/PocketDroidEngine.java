package dev.pocketdroid.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * PocketDroid's own lightweight VM supervisor and RFB/VNC screen-mirror engine.
 *
 * QEMU runs Android as a headless guest with exactly 1024 MiB of configured guest RAM.
 * The guest disk is a sparse qcow2 image stored outside Minecraft saves.
 */
public final class PocketDroidEngine {
    public static final int GUEST_RAM_MB = 4096;
    public static final int VNC_PORT = 5901;
    private static final int QMP_PORT = 4444;
    public static final String VIRTUAL_DISK_SIZE = "64G";

    private static final Identifier MIRROR_TEXTURE = Identifier.fromNamespaceAndPath("pocketdroid", "dynamic/android_mirror");
    private static final AtomicReference<Frame> FRAME = new AtomicReference<>();

    private static volatile String status = "Android engine is stopped.";
    private static volatile Process qemuProcess;
    private static volatile VncClient vncClient;
    private static DynamicTexture dynamicTexture;
    private static int textureWidth;
    private static int textureHeight;
    private static long uploadedRevision = -1L;

    private PocketDroidEngine() {}

    public record Frame(int width, int height, int[] pixels, long revision) {}
    public record EnginePaths(Path home, Path properties, Path disk, Path iso, Path kernel, Path initrd) {}

    public static String getStatus() {
        return status;
    }

    public static boolean isRunning() {
        Process process = qemuProcess;
        return process != null && process.isAlive();
    }

    public static Frame latestFrame() {
        return FRAME.get();
    }

    public static boolean hasInstalledAndroid() {
        return configuredFileExists("diskPath", paths().disk());
    }

    public static boolean hasInstallerIso() {
        return configuredFileExists("isoPath", paths().iso());
    }

    private static boolean configuredFileExists(String property, Path fallback) {
        try {
            EnginePaths enginePaths = paths();
            Properties config = loadConfig(enginePaths);
            Path configured = "diskPath".equals(property)
                    ? configuredDiskPath(config, enginePaths)
                    : configuredPath(config.getProperty(property, ""), fallback);
            return Files.isRegularFile(configured);
        } catch (IOException | RuntimeException exception) {
            return false;
        }
    }

    public static EnginePaths paths() {
        Path home = Path.of(System.getProperty("user.home", "."), ".pocketdroid");
        return new EnginePaths(home, home.resolve("pocketdroid.properties"),
                home.resolve("android17-storage.vhdx"), home.resolve("lineage-pc-android17.iso"),
                home.resolve("lineage-pc-kernel"), home.resolve("lineage-pc-initrd.img"));
    }

    public static synchronized String startInstaller() {
        return startAndroid17();
    }

    public static synchronized String startInstalledAndroid() {
        return startAndroid17();
    }

    /**
     * Boots the Android 17 LineageOS PC live image directly. Setup extracts the
     * kernel/initrd and prepares a writable storage drive, bypassing the old
     * Android-x86 boot menu while keeping /data persistent between launches.
     */
    private static String startAndroid17() {
        try {
            EnginePaths paths = paths();
            Files.createDirectories(paths.home());
            Properties config = loadConfig(paths);
            Path qemu = findExecutable(config.getProperty("qemuPath", ""), "qemu-system-x86_64");
            if (qemu == null) {
                status = "QEMU was not found. Open PocketDroid Setup and install QEMU first.";
                return status;
            }

            Path iso = configuredPath(config.getProperty("android17IsoPath",
                    config.getProperty("isoPath", "")), paths.iso());
            Path kernel = configuredPath(config.getProperty("kernelPath", ""), paths.kernel());
            Path initrd = configuredPath(config.getProperty("initrdPath", ""), paths.initrd());
            Path disk = configuredDiskPath(config, paths);
            if (!Files.isRegularFile(iso) || !Files.isRegularFile(kernel)
                    || !Files.isRegularFile(initrd) || !Files.isRegularFile(disk)) {
                status = "Android 17 is not prepared yet. Open PocketDroid Setup and choose Download Android 17 & Prepare.";
                return status;
            }

            if (isRunning()) {
                status = "Android 17 is already running.";
                ensureVncConnection();
                return status;
            }

            int guestRamMb = safeGuestRamMb(config.getProperty("memoryMb", Integer.toString(GUEST_RAM_MB)));
            closeVnc();
            FRAME.set(null);
            List<String> command = new ArrayList<>();
            command.add(qemu.toString());
            command.addAll(List.of(
                    "-name", "PocketDroid Android 17",
                    "-machine", machineWithAcceleration(),
                    "-cpu", "qemu64",
                    "-smp", guestRamMb >= 4096 ? "4" : "2",
                    "-m", Integer.toString(guestRamMb),
                    "-global", "ICH9-LPC.disable_s3=1",
                    "-global", "ICH9-LPC.disable_s4=1",
                    "-device", "virtio-vga,xres=480,yres=854",
                    "-display", "vnc=127.0.0.1:1",
                    "-device", "qemu-xhci,id=xhci",
                    "-device", "usb-tablet,bus=xhci.0",
                    "-device", "usb-kbd,bus=xhci.0",
                    "-qmp", "tcp:127.0.0.1:" + QMP_PORT + ",server=on,wait=off",
                    "-rtc", "base=localtime",
                    "-netdev", "user,id=net0",
                    "-device", "virtio-net-pci,netdev=net0",
                    "-drive", "file=" + disk + ",if=none,id=pocketdroid-media,format=vhdx",
                    // Present the writable exFAT VHDX as a removable USB disk so
                    // LineageOS PC's pc-init can discover lineage-pc-addons/ on it.
                    "-device", "usb-storage,bus=xhci.0,drive=pocketdroid-media,removable=on",
                    "-drive", "file=" + iso + ",media=cdrom,readonly=on",
                    "-kernel", kernel.toString(),
                    "-initrd", initrd.toString(),
                    "-append", "androidboot.hardware=pc androidboot.selinux=permissive "
                            + "firmware_class.path=/vendor/firmware console=ttyS0,115200 console=tty0 "
                            + "pc.src=lineage pc.live=1 pc.id=live pc.persist=1 quiet"
            ));

            Path log = paths.home().resolve("qemu.log");
            qemuProcess = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            status = "Booting persistent Android 17 directly with " + guestRamMb
                    + " MB RAM. The welcome tour opens automatically on first boot...";
            connectVncInBackground(qemuProcess);
            return status;
        } catch (Exception exception) {
            status = "Android 17 VM could not start: " + safeMessage(exception);
            return status;
        }
    }

    public static synchronized String stop() {
        closeVnc();
        Process process = qemuProcess;
        FRAME.set(null);
        if (process == null || !process.isAlive()) {
            qemuProcess = null;
            status = "Background Android is stopped.";
            return status;
        }
        status = "Sending Android a graceful shutdown request. Its data disk will be preserved.";
        Thread shutdown = new Thread(() -> {
            requestGuestPowerdown();
            try {
                if (!process.waitFor(20, TimeUnit.SECONDS)) {
                    process.destroy();
                    if (!process.waitFor(5, TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                        process.waitFor(2, TimeUnit.SECONDS);
                    }
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }
            synchronized (PocketDroidEngine.class) {
                if (qemuProcess == process) qemuProcess = null;
            }
            status = "Background Android stopped. Its virtual disk and installed apps are preserved.";
        }, "PocketDroid-VM-Shutdown");
        shutdown.setDaemon(true);
        shutdown.start();
        return status;
    }

    public static void clickNormalized(float xFraction, float yFraction) {
        pointerNormalized(xFraction, yFraction, 1);
        pointerNormalized(xFraction, yFraction, 0);
    }

    public static void pointerNormalized(float xFraction, float yFraction, int buttonMask) {
        VncClient client = vncClient;
        Frame frame = FRAME.get();
        if (client == null || frame == null || !Float.isFinite(xFraction) || !Float.isFinite(yFraction)) return;
        float x = Math.max(0.0F, Math.min(1.0F, xFraction));
        float y = Math.max(0.0F, Math.min(1.0F, yFraction));
        int mappedX = Math.max(0, Math.min(frame.width() - 1, Math.round(x * (frame.width() - 1))));
        int mappedY = Math.max(0, Math.min(frame.height() - 1, Math.round(y * (frame.height() - 1))));
        client.pointer(mappedX, mappedY, buttonMask & 7);
    }

    public static void scrollNormalized(double amount) {
        VncClient client = vncClient;
        Frame frame = FRAME.get();
        if (client == null || frame == null || amount == 0.0D || !Double.isFinite(amount)) return;
        client.scroll(frame.width() / 2, frame.height() / 2, amount > 0 ? 8 : 16);
    }

    /**
     * Android-x86 accepts Alt+F12 to rotate right and Alt+F11 to rotate back.
     * The user-facing R key toggles these guest shortcuts.
     */
    public static void rotateDisplayTo(boolean landscape) {
        VncClient client = vncClient;
        if (client != null) client.keyChord(0xFFE9, landscape ? 0xFFC9 : 0xFFC8);
    }

    public static void key(int keysym) {
        VncClient client = vncClient;
        if (client != null) client.keyTap(keysym);
    }

    public static Identifier updateTexture() {
        Frame frame = FRAME.get();
        if (frame == null) return null;
        if (frame.revision() == uploadedRevision && dynamicTexture != null) return MIRROR_TEXTURE;

        NativeImage image = new NativeImage(frame.width(), frame.height(), false);
        int[] pixels = frame.pixels();
        for (int y = 0, index = 0; y < frame.height(); y++) {
            for (int x = 0; x < frame.width(); x++, index++) {
                image.setPixel(x, y, pixels[index]);
            }
        }

        if (dynamicTexture == null || textureWidth != frame.width() || textureHeight != frame.height()) {
            if (dynamicTexture != null) {
                Minecraft.getInstance().getTextureManager().release(MIRROR_TEXTURE);
                dynamicTexture = null;
            }
            dynamicTexture = new NearestDynamicTexture(() -> "PocketDroid Android mirror", image);
            Minecraft.getInstance().getTextureManager().register(MIRROR_TEXTURE, dynamicTexture);
            textureWidth = frame.width();
            textureHeight = frame.height();
        } else {
            NativeImage previous = dynamicTexture.getPixels();
            if (previous != null) previous.copyFrom(image);
            image.close();
            dynamicTexture.upload();
        }
        uploadedRevision = frame.revision();
        return MIRROR_TEXTURE;
    }

    private static Properties loadConfig(EnginePaths paths) throws IOException {
        Properties config = new Properties();
        if (Files.isRegularFile(paths.properties())) {
            try (var reader = Files.newBufferedReader(paths.properties())) {
                config.load(reader);
            }
        } else {
            config.setProperty("qemuPath", "");
            config.setProperty("bootMode", "android17-persistent-live");
            config.setProperty("android17IsoPath", paths.iso().toString());
            config.setProperty("isoPath", paths.iso().toString());
            config.setProperty("kernelPath", paths.kernel().toString());
            config.setProperty("initrdPath", paths.initrd().toString());
            config.setProperty("diskPath", paths.disk().toString());
            config.setProperty("diskSize", VIRTUAL_DISK_SIZE);
            config.setProperty("memoryMb", Integer.toString(GUEST_RAM_MB));
            try (var writer = Files.newBufferedWriter(paths.properties())) {
                config.store(writer, "PocketDroid background Android engine. Blank qemuPath uses automatic detection.");
            }
        }
        return config;
    }


    /**
     * Prefer the Windows-native replacement when an older setup config still
     * points at the qemu-img VHDX. Setup keeps the legacy file intact, but a
     * previous Windows mount can leave that file locked by System.
     */
    private static Path configuredDiskPath(Properties config, EnginePaths paths) throws IOException {
        Path configured = configuredPath(config.getProperty("diskPath", ""), paths.disk());
        String filename = configured.getFileName() == null ? "" : configured.getFileName().toString();
        if (!"android17-storage.vhdx".equalsIgnoreCase(filename) && Files.isRegularFile(configured)) {
            return configured;
        }

        Path configuredFolder = configured.getParent() == null ? paths.home() : configured.getParent();
        String configuredDataFolder = config.getProperty("dataFolder", "");
        Path dataFolder = configuredDataFolder == null || configuredDataFolder.isBlank()
                ? configuredFolder : Path.of(configuredDataFolder.trim()).toAbsolutePath().normalize();
        List<Path> candidates = List.of(
                configuredFolder.resolve("android17-storage-windows.vhdx"),
                dataFolder.resolve("android17-storage-windows.vhdx"),
                paths.home().resolve("android17-storage-windows.vhdx")
        );
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                Path selected = candidate.toAbsolutePath().normalize();
                if (!selected.equals(configured)) {
                    config.setProperty("diskPath", selected.toString());
                    try (var writer = Files.newBufferedWriter(paths.properties())) {
                        config.store(writer, "PocketDroid configuration — Windows-compatible Android storage");
                    }
                }
                return selected;
            }
        }
        return configured;
    }

    private static Path configuredPath(String configured, Path fallback) {
        if (configured == null || configured.isBlank()) return fallback;
        return Path.of(configured.trim()).toAbsolutePath().normalize();
    }

    private static String safeDiskSize(String value) {
        if (value == null || !value.trim().matches("(?i)\\d{1,6}[KMGT]")) return VIRTUAL_DISK_SIZE;
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private static int safeGuestRamMb(String value) {
        try {
            int memory = Integer.parseInt(value);
            if (memory == 2048 || memory == 4096 || memory == 6144) return memory;
        } catch (NumberFormatException ignored) {
            // Use the Android 17 recommended default.
        }
        return GUEST_RAM_MB;
    }

    public static int getGuestRamMb() {
        try {
            return safeGuestRamMb(loadConfig(paths()).getProperty("memoryMb", Integer.toString(GUEST_RAM_MB)));
        } catch (IOException | RuntimeException exception) {
            return GUEST_RAM_MB;
        }
    }

    private static String machineWithAcceleration() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) return "q35,vmport=off,accel=whpx:tcg";
        if (os.contains("mac")) return "q35,vmport=off,accel=hvf:tcg";
        return "q35,vmport=off,accel=kvm:tcg";
    }

    private static void requestGuestPowerdown() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", QMP_PORT), 1500);
            socket.setSoTimeout(1500);
            try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                 var writer = new java.io.BufferedWriter(new java.io.OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))) {
                if (reader.readLine() == null) return; // QMP greeting.
                writer.write("{\"execute\":\"qmp_capabilities\"}\r\n");
                writer.flush();
                readQmpReply(reader);
                writer.write("{\"execute\":\"system_powerdown\"}\r\n");
                writer.flush();
                readQmpReply(reader);
            }
        } catch (IOException ignored) {
            // Fall back to process termination after the shutdown grace period.
        }
    }

    private static void readQmpReply(java.io.BufferedReader reader) throws IOException {
        for (int i = 0; i < 16; i++) {
            String line = reader.readLine();
            if (line == null) return;
            if (line.contains("\"return\":") || line.contains("\"error\":")) return;
            // QMP can send asynchronous events between command replies.
        }
        throw new IOException("QMP did not return a command response.");
    }

    private static Path findExecutable(String configured, String name) {
        if (configured != null && !configured.isBlank()) {
            Path path = Path.of(configured.trim());
            if (Files.isRegularFile(path)) return path;
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String exe = os.contains("win") ? name + ".exe" : name;
        List<Path> candidates = new ArrayList<>();
        Path home = Path.of(System.getProperty("user.home", "."));
        if (os.contains("win")) {
            candidates.add(Path.of("C:/Program Files/qemu", exe));
            candidates.add(Path.of("C:/Program Files/QEMU", exe));
            candidates.add(home.resolve("scoop/apps/qemu/current/" + exe));
        } else if (os.contains("mac")) {
            candidates.add(Path.of("/opt/homebrew/bin", exe));
            candidates.add(Path.of("/usr/local/bin", exe));
        } else {
            candidates.add(Path.of("/usr/bin", exe));
            candidates.add(Path.of("/usr/local/bin", exe));
        }
        for (Path candidate : candidates) if (Files.isRegularFile(candidate)) return candidate;
        return findOnPath(exe);
    }

    private static Path findQemuImg(Path qemu) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String name = os.contains("win") ? "qemu-img.exe" : "qemu-img";
        Path beside = qemu.getParent().resolve(name);
        return Files.isRegularFile(beside) ? beside : findExecutable("", "qemu-img");
    }

    private static Path findOnPath(String executable) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String command = os.contains("win") ? "where.exe" : "which";
        try {
            Process process = new ProcessBuilder(command, executable).redirectErrorStream(true).start();
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            if (process.exitValue() != 0) return null;
            try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(process.getInputStream()))) {
                String found = reader.readLine();
                return found == null || found.isBlank() ? null : Path.of(found.trim());
            }
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void connectVncInBackground(Process process) {
        Thread thread = new Thread(() -> {
            long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
            while (System.nanoTime() < deadline && process.isAlive()) {
                try {
                    VncClient client = new VncClient();
                    client.connect("127.0.0.1", VNC_PORT);
                    vncClient = client;
                    status = "Android is running in the background. Live screen mirror connected.";
                    client.readLoop();
                    if (process.isAlive()) status = "Android mirror disconnected. Re-open the phone to reconnect.";
                    return;
                } catch (Exception exception) {
                    try {
                        Thread.sleep(500);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
            if (!process.isAlive()) status = "Android VM exited. Check " + paths().home().resolve("qemu.log");
            else status = "Timed out connecting to the Android screen mirror. Check qemu.log.";
        }, "PocketDroid-VNC");
        thread.setDaemon(true);
        thread.start();
    }

    private static synchronized void ensureVncConnection() {
        if (vncClient != null || !isRunning()) return;
        Process process = qemuProcess;
        connectVncInBackground(process);
    }

    private static synchronized void closeVnc() {
        VncClient client = vncClient;
        vncClient = null;
        if (client != null) client.close();
        if (dynamicTexture != null) {
            Minecraft.getInstance().execute(() -> {
                try {
                    Minecraft.getInstance().getTextureManager().release(MIRROR_TEXTURE);
                } catch (Exception ignored) {
                    // The game may be shutting down while the VM keeps running.
                }
            });
            dynamicTexture = null;
        }
        uploadedRevision = -1L;
    }


    /**
     * Dynamic textures in 1.21.11 use a separate GPU sampler. Returning the
     * cached nearest-neighbour sampler keeps the mirrored Android framebuffer
     * crisp when Minecraft scales it to the phone viewport.
     */
    private static final class NearestDynamicTexture extends DynamicTexture {
        private NearestDynamicTexture(java.util.function.Supplier<String> label, NativeImage image) {
            super(label, image);
        }

        @Override
        public GpuSampler getSampler() {
            return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        }
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    private static final class VncClient implements AutoCloseable {
        private Socket socket;
        private DataInputStream input;
        private DataOutputStream output;
        private volatile boolean running;
        private int width;
        private int height;
        private int bytesPerPixel;
        private boolean bigEndianPixels;
        private int redMax;
        private int greenMax;
        private int blueMax;
        private int redShift;
        private int greenShift;
        private int blueShift;
        private int[] framebuffer;

        void connect(String host, int port) throws IOException {
            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), 1800);
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(0);
            input = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            handshake();
            running = true;
        }

        private void handshake() throws IOException {
            byte[] serverVersion = new byte[12];
            input.readFully(serverVersion);
            String version = new String(serverVersion, StandardCharsets.US_ASCII);
            if (!version.startsWith("RFB 003.")) throw new IOException("Unsupported VNC server version: " + version);
            output.write("RFB 003.008\n".getBytes(StandardCharsets.US_ASCII));
            output.flush();

            int count = input.readUnsignedByte();
            if (count <= 0) throw new IOException("VNC server offered no authentication methods.");
            byte[] types = new byte[count];
            input.readFully(types);
            boolean noneAuth = false;
            for (byte type : types) if ((type & 0xFF) == 1) noneAuth = true;
            if (!noneAuth) throw new IOException("VNC must allow unauthenticated localhost connections for PocketDroid.");
            output.writeByte(1);
            output.flush();
            if (input.readInt() != 0) throw new IOException("VNC authentication failed.");

            output.writeByte(1); // Shared session.
            output.flush();
            width = input.readUnsignedShort();
            height = input.readUnsignedShort();
            byte[] serverPixelFormat = new byte[16];
            input.readFully(serverPixelFormat);
            configurePixelFormat(serverPixelFormat);
            long nameLength = Integer.toUnsignedLong(input.readInt());
            if (nameLength > 65536) throw new IOException("VNC desktop name is unexpectedly large.");
            skipFully(input, (int) nameLength);
            if (width <= 0 || height <= 0 || width > 4096 || height > 4096) {
                throw new IOException("Invalid VNC framebuffer dimensions: " + width + "x" + height);
            }
            framebuffer = new int[width * height];

            // Keep the server's advertised pixel format and decode it explicitly.
            // This avoids assuming byte order or channel shifts that may differ by QEMU build.

            // Raw rectangles plus DesktopSize updates. No compression/decompression libraries needed.
            output.writeByte(2);
            output.writeByte(0);
            output.writeShort(2);
            output.writeInt(0);
            output.writeInt(-223);
            requestFrame(false);
            output.flush();
        }

        void readLoop() throws IOException {
            while (running && !socket.isClosed()) {
                int message = input.readUnsignedByte();
                switch (message) {
                    case 0 -> readFramebufferUpdate();
                    case 1 -> {
                        input.readUnsignedByte(); // padding
                        input.readUnsignedShort(); // first colour
                        int colours = input.readUnsignedShort();
                        skipFully(input, colours * 6);
                    }
                    case 2 -> { /* Bell. */ }
                    case 3 -> {
                        skipFully(input, 3);
                        long length = Integer.toUnsignedLong(input.readInt());
                        if (length > 1_048_576) throw new IOException("VNC clipboard payload too large.");
                        skipFully(input, (int) length);
                    }
                    default -> throw new IOException("Unsupported VNC server message " + message);
                }
            }
        }

        private void configurePixelFormat(byte[] format) throws IOException {
            int bitsPerPixel = format[0] & 0xFF;
            int depth = format[1] & 0xFF;
            bigEndianPixels = format[2] != 0;
            boolean trueColour = format[3] != 0;
            redMax = unsignedShort(format, 4);
            greenMax = unsignedShort(format, 6);
            blueMax = unsignedShort(format, 8);
            redShift = format[10] & 0xFF;
            greenShift = format[11] & 0xFF;
            blueShift = format[12] & 0xFF;

            if (!trueColour || (bitsPerPixel != 8 && bitsPerPixel != 16 && bitsPerPixel != 32)
                    || depth <= 0 || depth > bitsPerPixel
                    || redMax <= 0 || greenMax <= 0 || blueMax <= 0
                    || redShift + Integer.SIZE < redShift
                    || greenShift + Integer.SIZE < greenShift
                    || blueShift + Integer.SIZE < blueShift
                    || redShift + 16 > bitsPerPixel || greenShift + 16 > bitsPerPixel
                    || blueShift + 16 > bitsPerPixel) {
                throw new IOException("Unsupported QEMU VNC pixel format: " + bitsPerPixel
                        + " bpp, " + depth + " depth.");
            }
            bytesPerPixel = bitsPerPixel / 8;
        }

        private static int unsignedShort(byte[] bytes, int offset) {
            return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
        }

        private int decodeArgb(byte[] bytes, int offset) {
            long pixel = 0L;
            if (bigEndianPixels) {
                for (int i = 0; i < bytesPerPixel; i++) {
                    pixel = (pixel << 8) | (bytes[offset + i] & 0xFFL);
                }
            } else {
                for (int i = 0; i < bytesPerPixel; i++) {
                    pixel |= (bytes[offset + i] & 0xFFL) << (8 * i);
                }
            }

            int red = (int) (((pixel >>> redShift) & redMax) * 255L / redMax);
            int green = (int) (((pixel >>> greenShift) & greenMax) * 255L / greenMax);
            int blue = (int) (((pixel >>> blueShift) & blueMax) * 255L / blueMax);
            return 0xFF000000 | (red << 16) | (green << 8) | blue;
        }

        private void readFramebufferUpdate() throws IOException {
            input.readUnsignedByte();
            int rectangles = input.readUnsignedShort();
            boolean changed = false;
            for (int r = 0; r < rectangles; r++) {
                int x = input.readUnsignedShort();
                int y = input.readUnsignedShort();
                int rectWidth = input.readUnsignedShort();
                int rectHeight = input.readUnsignedShort();
                int encoding = input.readInt();
                if (encoding == 0) {
                    if ((long) rectWidth * rectHeight > 16_777_216L) throw new IOException("VNC frame is too large.");
                    byte[] raw = new byte[Math.multiplyExact(Math.multiplyExact(rectWidth, rectHeight), bytesPerPixel)];
                    input.readFully(raw);
                    for (int row = 0, offset = 0; row < rectHeight; row++) {
                        int targetY = y + row;
                        for (int col = 0; col < rectWidth; col++, offset += bytesPerPixel) {
                            if (targetY < 0 || targetY >= height) continue;
                            int targetX = x + col;
                            if (targetX < 0 || targetX >= width) continue;
                            framebuffer[targetY * width + targetX] = decodeArgb(raw, offset);
                        }
                    }
                    changed = true;
                } else if (encoding == -223) {
                    if (rectWidth <= 0 || rectHeight <= 0 || rectWidth > 4096 || rectHeight > 4096) {
                        throw new IOException("Invalid resized framebuffer.");
                    }
                    width = rectWidth;
                    height = rectHeight;
                    framebuffer = new int[width * height];
                    changed = true;
                } else {
                    throw new IOException("Unsupported VNC rectangle encoding " + encoding + ". QEMU must send raw frames.");
                }
            }
            if (changed) FRAME.set(new Frame(width, height, Arrays.copyOf(framebuffer, framebuffer.length), System.nanoTime()));
            requestFrame(true);
            output.flush();
        }

        private synchronized void requestFrame(boolean incremental) throws IOException {
            output.writeByte(3);
            output.writeByte(incremental ? 1 : 0);
            output.writeShort(0);
            output.writeShort(0);
            output.writeShort(width);
            output.writeShort(height);
        }

        synchronized void click(int x, int y) {
            pointer(x, y, 1);
            pointer(x, y, 0);
        }

        synchronized void pointer(int x, int y, int buttonMask) {
            try {
                output.writeByte(5); // RFB PointerEvent
                output.writeByte(buttonMask & 7);
                output.writeShort(x);
                output.writeShort(y);
                output.flush();
            } catch (IOException ignored) {
                // The viewer reports a disconnect in its status text.
            }
        }

        synchronized void scroll(int x, int y, int wheelMask) {
            pointer(x, y, wheelMask);
            pointer(x, y, 0);
        }

        synchronized void keyTap(int keysym) {
            try {
                writeKey(keysym, true);
                writeKey(keysym, false);
                output.flush();
            } catch (IOException ignored) {
                // The viewer reports a disconnect in its status text.
            }
        }

        synchronized void keyChord(int modifierKeysym, int keyKeysym) {
            try {
                writeKey(modifierKeysym, true);
                writeKey(keyKeysym, true);
                writeKey(keyKeysym, false);
                writeKey(modifierKeysym, false);
                output.flush();
            } catch (IOException ignored) {
                // The guest may not be connected yet or may have disconnected.
            }
        }

        private void writeKey(int keysym, boolean down) throws IOException {
            output.writeByte(4);
            output.writeByte(down ? 1 : 0);
            output.writeShort(0);
            output.writeInt(keysym);
        }

        @Override
        public void close() {
            running = false;
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // Already disconnected.
                }
            }
        }

        private static void skipFully(DataInputStream input, int bytes) throws IOException {
            int remaining = bytes;
            while (remaining > 0) {
                int skipped = input.skipBytes(remaining);
                if (skipped <= 0) {
                    if (input.read() < 0) throw new IOException("Unexpected end of VNC stream.");
                    skipped = 1;
                }
                remaining -= skipped;
            }
        }
    }
}