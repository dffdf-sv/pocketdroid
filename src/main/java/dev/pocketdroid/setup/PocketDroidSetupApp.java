package dev.pocketdroid.setup;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.util.zip.GZIPInputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.security.MessageDigest;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Windows companion application that prepares QEMU, Android ISO, the persistent
 * sparse data disk, and the exact properties file consumed by the PocketDroid mod.
 */
public final class PocketDroidSetupApp {
    private static final String VERSION = "1.3.22";
    private static final String WINGET_QEMU_ID = "SoftwareFreedomConservancy.QEMU";
    private static final String QEMU_INSTALLER_URL =
            "https://qemu.weilnetz.de/w64/qemu-w64-setup-20261218.exe";
    // SHA-512 published alongside the official Windows installer.
    private static final String QEMU_INSTALLER_SHA512 =
            "ce9e978ccf715a9cb987c7097ce7e99eb60567af771672eb215895943e89e3e0fa86dafa21394cd4dcfcb9b3f796515c43daa3dd1bef8983917bcc0466a6d2c8";
    private static final long MIN_QEMU_INSTALLER_BYTES = 100L * 1024L * 1024L;
    private static final String ANDROID17_ISO_URL =
            "https://download.capivapp.com.br/ISO/lineageos-pc-latest.iso";
    private static final String ANDROID17_SHA256_URL = ANDROID17_ISO_URL + ".sha256";
    private static final long MIN_ISO_BYTES = 2L * 1024L * 1024L * 1024L;
    private static final long RECOMMENDED_FREE_BYTES = 20L * 1024L * 1024L * 1024L;

    private final JFrame frame = new JFrame("PocketDroid Setup");
    private final JTextField isoField = new JTextField(42);
    private final JTextField folderField = new JTextField(42);
    private final JComboBox<String> diskSize = new JComboBox<>(new String[]{
            "32 GB — basic Android",
            "64 GB — recommended",
            "128 GB — lots of apps and files",
            "256 GB — large app/media library"
    });
    private final JComboBox<String> guestRam = new JComboBox<>(new String[]{
            "2 GB — experimental",
            "4 GB — recommended for Android 17",
            "6 GB — upstream QEMU profile"
    });
    private final JLabel qemuStatus = new JLabel("Checking QEMU…");
    private final JLabel diskStatus = new JLabel("64 GB virtual maximum · dynamically expanding VHDX");
    private final JLabel freeSpaceStatus = new JLabel("Checking free disk space…");
    private final JLabel status = new JLabel("Ready");
    private final JProgressBar progress = new JProgressBar();
    private final JTextArea log = new JTextArea(9, 72);
    private final List<JButton> actionButtons = new ArrayList<>();

    private PocketDroidSetupApp() {
        buildUi();
        refreshQemuStatus();
        refreshFreeSpace();
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // Use the Java default look and feel if Windows LAF is not available.
            }
            new PocketDroidSetupApp().frame.setVisible(true);
        });
    }

    private void buildUi() {
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setMinimumSize(new Dimension(850, 690));
        frame.setSize(940, 790);
        frame.setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBorder(new EmptyBorder(18, 20, 16, 20));
        root.setBackground(new java.awt.Color(17, 21, 31));

        JPanel header = new JPanel(new BorderLayout(6, 6));
        header.setOpaque(false);
        JLabel title = new JLabel("PocketDroid Setup");
        title.setForeground(new java.awt.Color(245, 248, 255));
        title.setFont(new Font("Segoe UI", Font.BOLD, 27));
        JLabel subtitle = new JLabel("Prepare a background Android VM for your Minecraft phone");
        subtitle.setForeground(new java.awt.Color(166, 181, 205));
        subtitle.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        header.add(title, BorderLayout.NORTH);
        header.add(subtitle, BorderLayout.CENTER);
        root.add(header, BorderLayout.NORTH);

        JPanel content = new JPanel(new GridBagLayout());
        content.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(0, 0, 10, 0);

        JPanel qemuPanel = section("1  ·  QEMU virtual machine engine");
        qemuPanel.add(qemuStatus, BorderLayout.CENTER);
        JButton installQemu = button("Install QEMU automatically");
        installQemu.addActionListener(e -> installQemu());
        addButton(installQemu);
        JPanel qemuActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        qemuActions.setOpaque(false);
        qemuActions.add(installQemu);
        qemuActions.add(linkButton("QEMU download page", "https://www.qemu.org/download/"));
        qemuPanel.add(qemuActions, BorderLayout.SOUTH);
        content.add(qemuPanel, gbc);

        gbc.gridy++;
        JPanel isoPanel = section("2  ·  Android 17 system image");
        isoField.setEditable(false);
        isoField.setText("Downloaded automatically when you prepare PocketDroid.");
        styleField(isoField);
        isoPanel.add(isoField, BorderLayout.CENTER);
        JLabel imageInfo = label("Latest LineageOS 24 PC image (Android 17, x86-64). PocketDroid downloads it, verifies SHA-256 and extracts its direct-boot files automatically. No old Android-x86 boot menu or manual ISO selection.");
        imageInfo.setForeground(new java.awt.Color(166, 181, 205));
        isoPanel.add(imageInfo, BorderLayout.SOUTH);
        content.add(isoPanel, gbc);

        gbc.gridy++;
        JPanel storagePanel = section("3  ·  Android storage (outside Minecraft)");
        folderField.setEditable(false);
        folderField.setText(defaultDataFolder().toString());
        styleField(folderField);
        JButton chooseFolder = button("Choose folder…");
        chooseFolder.addActionListener(e -> chooseFolder());
        addButton(chooseFolder);
        JPanel folderRow = new JPanel(new BorderLayout(8, 0));
        folderRow.setOpaque(false);
        folderRow.add(folderField, BorderLayout.CENTER);
        folderRow.add(chooseFolder, BorderLayout.EAST);
        storagePanel.add(folderRow, BorderLayout.NORTH);

        JPanel sizeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        sizeRow.setOpaque(false);
        JLabel sizeLabel = label("Android storage limit:");
        sizeRow.add(sizeLabel);
        diskSize.setSelectedIndex(1);
        diskSize.setFocusable(false);
        diskSize.addActionListener(e -> updateDiskStatus());
        sizeRow.add(diskSize);
        JLabel ramLabel = label("Guest RAM:");
        sizeRow.add(ramLabel);
        guestRam.setSelectedIndex(1);
        guestRam.setFocusable(false);
        sizeRow.add(guestRam);
        storagePanel.add(sizeRow, BorderLayout.CENTER);

        diskStatus.setForeground(new java.awt.Color(117, 218, 178));
        freeSpaceStatus.setForeground(new java.awt.Color(166, 181, 205));
        JPanel storageNotes = new JPanel(new GridBagLayout());
        storageNotes.setOpaque(false);
        GridBagConstraints note = new GridBagConstraints();
        note.gridx = 0;
        note.gridy = 0;
        note.anchor = GridBagConstraints.WEST;
        note.insets = new Insets(2, 0, 2, 0);
        storageNotes.add(diskStatus, note);
        note.gridy++;
        storageNotes.add(freeSpaceStatus, note);
        note.gridy++;
        JLabel noteText = label("Keep at least 12 GB free on the selected drive. The Android ISO stays outside the VHDX and is attached to QEMU as a read-only CD-ROM. The VHDX stores persistent Android data.");
        noteText.setForeground(new java.awt.Color(166, 181, 205));
        storageNotes.add(noteText, note);
        storagePanel.add(storageNotes, BorderLayout.SOUTH);
        content.add(storagePanel, gbc);

        gbc.gridy++;
        JPanel preparePanel = section("4  ·  Prepare PocketDroid");
        JLabel prepareText = label("Installs QEMU if needed, downloads and verifies Android 17, extracts its kernel/initrd and persistent-data template, prepares a writable VHDX and configures direct boot with the ISO attached as a virtual CD-ROM.");
        preparePanel.add(prepareText, BorderLayout.NORTH);
        JButton prepare = button("Download Android 17 & Prepare");
        prepare.setFont(new Font("Segoe UI", Font.BOLD, 14));
        prepare.addActionListener(e -> prepareVm());
        addButton(prepare);
        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 8));
        actionRow.setOpaque(false);
        actionRow.add(prepare);
        JButton openFolder = button("Open PocketDroid folder");
        openFolder.addActionListener(e -> openPath(Path.of(folderField.getText().trim())));
        addButton(openFolder);
        actionRow.add(openFolder);
        preparePanel.add(actionRow, BorderLayout.CENTER);
        JLabel afterText = label("After preparation: launch Minecraft → open PocketDroid → Boot Android 17. The welcome tour opens automatically; apps and settings are saved between launches.");
        afterText.setForeground(new java.awt.Color(117, 218, 178));
        preparePanel.add(afterText, BorderLayout.SOUTH);
        content.add(preparePanel, gbc);

        JScrollPane contentScroll = new JScrollPane(content);
        contentScroll.setBorder(null);
        contentScroll.getViewport().setOpaque(false);
        contentScroll.setOpaque(false);
        contentScroll.getVerticalScrollBar().setUnitIncrement(18);
        root.add(contentScroll, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(8, 6));
        footer.setOpaque(false);
        log.setEditable(false);
        log.setLineWrap(true);
        log.setWrapStyleWord(true);
        log.setFont(new Font("Consolas", Font.PLAIN, 11));
        log.setBackground(new java.awt.Color(10, 13, 20));
        log.setForeground(new java.awt.Color(195, 208, 229));
        log.setBorder(new EmptyBorder(8, 9, 8, 9));
        JScrollPane logScroll = new JScrollPane(log);
        logScroll.setPreferredSize(new Dimension(800, 125));
        logScroll.setBorder(BorderFactory.createLineBorder(new java.awt.Color(48, 58, 77)));
        footer.add(logScroll, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(8, 4));
        bottom.setOpaque(false);
        status.setForeground(new java.awt.Color(233, 239, 249));
        progress.setStringPainted(false);
        progress.setVisible(false);
        bottom.add(status, BorderLayout.NORTH);
        bottom.add(progress, BorderLayout.CENTER);
        footer.add(bottom, BorderLayout.SOUTH);
        root.add(footer, BorderLayout.SOUTH);

        frame.setContentPane(root);
        appendLog("PocketDroid Setup " + VERSION + " ready.");
        appendLog("VM RAM: " + selectedGuestRamMb() + " MB. Android 17 persistent data stays outside Minecraft saves.");
    }

    private JPanel section(String heading) {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setOpaque(true);
        panel.setBackground(new java.awt.Color(27, 33, 47));
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new java.awt.Color(52, 64, 86)),
                new EmptyBorder(10, 12, 10, 12)));
        JLabel title = label(heading);
        title.setFont(new Font("Segoe UI", Font.BOLD, 13));
        title.setForeground(new java.awt.Color(238, 243, 251));
        panel.add(title, BorderLayout.NORTH);
        return panel;
    }

    private JLabel label(String text) {
        JLabel label = new JLabel(text);
        label.setForeground(new java.awt.Color(202, 213, 231));
        label.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        return label;
    }

    private JButton button(String text) {
        JButton button = new JButton(text);
        button.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        button.setFocusPainted(false);
        button.setBackground(new java.awt.Color(62, 79, 113));
        button.setForeground(java.awt.Color.WHITE);
        button.setBorder(new EmptyBorder(7, 12, 7, 12));
        return button;
    }

    private JButton linkButton(String text, String url) {
        JButton button = new JButton(text);
        button.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        button.setFocusPainted(false);
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setForeground(new java.awt.Color(143, 178, 239));
        button.addActionListener(e -> openUrl(url));
        return button;
    }

    private void styleField(JTextField field) {
        field.setBackground(new java.awt.Color(13, 18, 28));
        field.setForeground(new java.awt.Color(230, 237, 249));
        field.setCaretColor(java.awt.Color.WHITE);
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new java.awt.Color(59, 71, 94)),
                new EmptyBorder(6, 8, 6, 8)));
    }

    private void addButton(JButton button) {
        actionButtons.add(button);
    }

    private void chooseFolder() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Choose where Android app data will be stored");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setCurrentDirectory(Path.of(folderField.getText()).toFile());
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            folderField.setText(chooser.getSelectedFile().toPath().toAbsolutePath().toString());
            refreshFreeSpace();
        }
    }

    private void installQemu() {
        Path qemu = findQemu();
        Path qemuImg = qemu == null ? null : findQemuImg(qemu);
        if (qemu != null && qemuImg != null) {
            refreshQemuStatus();
            showInfo("QEMU is already installed and qemu-img was found.");
            return;
        }
        runTask("Installing QEMU…", () -> {
            Path installed = installQemuAutomatically();
            return "QEMU installed and ready: " + installed;
        });
    }

    private void prepareVm() {
        runTask("Preparing Android 17 for PocketDroid…", () -> {
            Path qemu = findQemu();
            if (qemu == null || findQemuImg(qemu) == null) qemu = installQemuAutomatically();
            Path qemuImg = findQemuImg(qemu);
            if (qemuImg == null) throw new IOException("qemu-img was not found beside QEMU.");

            Path dataFolder = Path.of(folderField.getText().trim()).toAbsolutePath().normalize();
            Files.createDirectories(dataFolder);

            Path iso = dataFolder.resolve("lineage-pc-android17.iso");
            String checksum = fetchAndroid17Checksum();
            boolean existingIsoIsValid = Files.isRegularFile(iso) && Files.size(iso) >= MIN_ISO_BYTES
                    && checksum.equalsIgnoreCase(sha256(iso));
            long freeBeforeImage = Files.getFileStore(dataFolder).getUsableSpace();
            long minimumFreeBeforeImage = existingIsoIsValid
                    ? 10L * 1024L * 1024L * 1024L
                    : 15L * 1024L * 1024L * 1024L;
            if (freeBeforeImage < minimumFreeBeforeImage) {
                throw new IOException("Not enough free space to prepare Android 17. "
                        + "Keep at least " + formatBytes(minimumFreeBeforeImage)
                        + (existingIsoIsValid ? " free with the Android ISO already downloaded. "
                           : " free before the first download (the ISO is about 3 GB). ")
                        + "Choose a folder on a drive with more free space or free up space.");
            }
            if (existingIsoIsValid) {
                appendLog("Existing Android 17 ISO passed its SHA-256 checksum.");
            } else {
                Files.deleteIfExists(iso);
                downloadAndroid17Iso(iso);
                if (!checksum.equalsIgnoreCase(sha256(iso))) {
                    Files.deleteIfExists(iso);
                    throw new IOException("Android 17 ISO SHA-256 verification failed. The downloaded image was deleted.");
                }
                appendLog("Android 17 ISO checksum verified.");
            }

            // QEMU maps the kernel and initrd while Android is running. Never
            // overwrite the stable filenames from an earlier Setup run: a mapped
            // initrd causes Windows ERROR_USER_MAPPED_FILE. Tie boot files to the
            // verified ISO checksum so new versions use new paths and old VMs keep
            // their original files until they have stopped.
            String bootImageId = checksum.substring(0, 12);
            Path kernelBase = dataFolder.resolve("lineage-pc-kernel-" + bootImageId + ".img");
            Path initrdBase = dataFolder.resolve("lineage-pc-initrd-" + bootImageId + ".img");
            Path kernel = extractIsoFile(iso, "lineage/kernel", kernelBase);
            Path initrd = extractIsoFile(iso, "lineage/initrd.img", initrdBase);
            Path pcx = dataFolder.resolve("android17-userdata.pcx");
            extractInitrdFile(initrd, "persist/userdata.pcx", pcx);
            if (Files.size(kernel) < 1024L * 1024L || Files.size(kernel) > 256L * 1024L * 1024L) {
                throw new IOException("The Android 17 ISO contains an unexpected kernel size.");
            }
            if (Files.size(initrd) < 1024L * 1024L || Files.size(initrd) > 2L * 1024L * 1024L * 1024L) {
                throw new IOException("The Android 17 ISO contains an unexpected initrd size.");
            }

            // The ISO remains on the host and is attached to QEMU as a read-only CD-ROM.
            // The VHDX only contains the 8 GB persistent userdata image. Check
            // host-drive space before asking Windows to mount or format anything.
            long requestedDataBytes = 8L * 1024L * 1024L * 1024L;
            // Preserve old qemu-img VHDX files: its Windows backend marks them as
            // NTFS sparse files, which Windows Mount-DiskImage refuses to attach.
            Path legacyDisk = dataFolder.resolve("android17-storage.vhdx");
            Path windowsDisk = dataFolder.resolve("android17-storage-windows.vhdx");
            Path disk = Files.exists(windowsDisk) || Files.exists(legacyDisk) ? windowsDisk : legacyDisk;
            long existingVhdxBytes = Files.exists(disk) ? Files.size(disk) : 0L;
            long vhdxPayloadBytes = requestedDataBytes;
            long requiredAdditionalBytes = Math.max(0L, vhdxPayloadBytes - existingVhdxBytes)
                    + 1024L * 1024L * 1024L;
            long freeAfterDownload = Files.getFileStore(dataFolder).getUsableSpace();
            if (freeAfterDownload < requiredAdditionalBytes) {
                throw new IOException("Not enough free space to prepare Android 17 storage. "
                        + "This drive needs about " + formatBytes(requiredAdditionalBytes)
                        + " free for the VHDX data and safety margin, but only "
                        + formatBytes(freeAfterDownload) + " is available. Choose a folder on a drive "
                        + "with more free space or free up space, then try again. Existing Android data was not changed.");
            }

            String virtualSize = selectedDiskSize();
            if (Files.exists(legacyDisk) && disk.equals(windowsDisk) && !Files.exists(windowsDisk)) {
                appendLog("Preserving the previous QEMU-created VHDX. Creating a Windows-compatible replacement alongside it.");
            } else if (Files.exists(disk)) {
                appendLog("Existing Windows-compatible Android 17 VHDX found. Its persistent user data will be preserved.");
            } else {
                appendLog("Creating a Windows-native expandable VHDX without the NTFS sparse-file flag…");
            }

            // Windows DiskPart creates a dynamic VHDX that can be attached through Mount-DiskImage.
            preparePersistentMedia(disk, iso, pcx, requestedDataBytes);

            Properties config = new Properties();
            config.setProperty("qemuPath", qemu.toString());
            config.setProperty("bootMode", "android17-persistent-live");
            config.setProperty("android17IsoPath", iso.toString());
            config.setProperty("isoPath", iso.toString());
            config.setProperty("kernelPath", kernel.toString());
            config.setProperty("initrdPath", initrd.toString());
            config.setProperty("diskPath", disk.toString());
            config.setProperty("diskSize", virtualSize);
            config.setProperty("memoryMb", Integer.toString(selectedGuestRamMb()));
            config.setProperty("dataFolder", dataFolder.toString());

            Path propertiesFile = defaultDataFolder().resolve("pocketdroid.properties");
            Files.createDirectories(propertiesFile.getParent());
            try (BufferedWriter writer = Files.newBufferedWriter(propertiesFile, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                config.store(writer, "PocketDroid Setup " + VERSION + " — persistent Android 17 VM");
            }
            SwingUtilities.invokeLater(() -> isoField.setText(iso.toString()));
            return "Android 17 is prepared for direct persistent boot. Image: " + formatBytes(Files.size(iso))
                    + " | guest RAM: " + selectedGuestRamMb() + " MB"
                    + " | persistent VHDX: " + virtualSize + " | config: " + propertiesFile;
        });
    }

    private long selectedDiskBytes() {
        String value = selectedDiskSize();
        long amount = Long.parseLong(value.substring(0, value.length() - 1));
        return amount * 1024L * 1024L * 1024L;
    }

    private int selectedGuestRamMb() {
        return switch (guestRam.getSelectedIndex()) {
            case 0 -> 2048;
            case 2 -> 6144;
            default -> 4096;
        };
    }

    private String fetchAndroid17Checksum() throws Exception {
        HttpURLConnection connection = (HttpURLConnection) URI.create(ANDROID17_SHA256_URL).toURL().openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(60000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "PocketDroid-Setup/" + VERSION);
        try {
            int response = connection.getResponseCode();
            if (response < 200 || response >= 300) throw new IOException("Android 17 checksum server returned HTTP " + response);
            if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) {
                throw new IOException("Android 17 checksum download redirected away from HTTPS.");
            }
            String body;
            try (InputStream input = connection.getInputStream()) {
                body = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(?i)\\b([a-f0-9]{64})\\b").matcher(body);
            if (!matcher.find()) throw new IOException("The Android 17 checksum sidecar contains no valid SHA-256 hash.");
            return matcher.group(1).toLowerCase(Locale.ROOT);
        } finally {
            connection.disconnect();
        }
    }

    private void downloadAndroid17Iso(Path destination) throws Exception {
        Files.createDirectories(destination.getParent());
        Path partial = destination.resolveSibling(destination.getFileName() + ".part");
        Files.deleteIfExists(partial);
        HttpURLConnection connection = (HttpURLConnection) URI.create(ANDROID17_ISO_URL).toURL().openConnection();
        connection.setConnectTimeout(30000);
        connection.setReadTimeout(120000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "PocketDroid-Setup/" + VERSION);
        try {
            int response = connection.getResponseCode();
            if (response < 200 || response >= 300) throw new IOException("Android 17 image server returned HTTP " + response);
            if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) {
                throw new IOException("Android 17 image download redirected away from HTTPS.");
            }
            long total = connection.getContentLengthLong();
            if (total > 0 && total < MIN_ISO_BYTES) throw new IOException("The Android 17 image response is too small.");
            long downloaded = 0;
            appendLog("Downloading the Android 17 x86-64 image (about 3 GB)…");
            try (InputStream input = connection.getInputStream();
                 var output = Files.newOutputStream(partial, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[1024 * 1024];
                int count;
                long lastUpdate = 0;
                while ((count = input.read(buffer)) >= 0) {
                    if (count == 0) continue;
                    output.write(buffer, 0, count);
                    downloaded += count;
                    if (System.nanoTime() - lastUpdate > 500_000_000L) {
                        long current = downloaded;
                        long length = total;
                        SwingUtilities.invokeLater(() -> {
                            if (length > 0) {
                                progress.setIndeterminate(false);
                                progress.setValue((int) Math.min(100, current * 100 / length));
                            } else {
                                progress.setIndeterminate(true);
                            }
                            status.setText("Downloading Android 17: " + formatBytes(current)
                                    + (length > 0 ? " / " + formatBytes(length) : ""));
                        });
                        lastUpdate = System.nanoTime();
                    }
                }
            }
            if (downloaded < MIN_ISO_BYTES) throw new IOException("The Android 17 image download is incomplete.");
            Files.move(partial, destination, StandardCopyOption.REPLACE_EXISTING);
            appendLog("Downloaded Android 17 image (" + formatBytes(downloaded) + ").");
        } finally {
            connection.disconnect();
            Files.deleteIfExists(partial);
        }
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) {
                if (count > 0) digest.update(buffer, 0, count);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private record Iso9660Entry(long extentLba, long size, int extendedAttributeBlocks, boolean directory) {}

    private static long unsignedLe32(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFFL)
                | ((bytes[offset + 1] & 0xFFL) << 8)
                | ((bytes[offset + 2] & 0xFFL) << 16)
                | ((bytes[offset + 3] & 0xFFL) << 24);
    }

    private static Iso9660Entry parseIsoRecord(byte[] record) throws IOException {
        if (record.length < 34 || (record[0] & 0xFF) < 34) throw new IOException("Invalid ISO9660 directory record.");
        long extent = unsignedLe32(record, 2);
        long size = unsignedLe32(record, 10);
        int flags = record[25] & 0xFF;
        int nameLength = record[32] & 0xFF;
        if (33 + nameLength > (record[0] & 0xFF)) throw new IOException("Invalid ISO9660 filename record.");
        return new Iso9660Entry(extent, size, record[1] & 0xFF, (flags & 0x02) != 0);
    }

    private static String isoName(byte[] record) {
        int length = record[32] & 0xFF;
        String name = new String(record, 33, length, java.nio.charset.StandardCharsets.US_ASCII);
        int version = name.indexOf(';');
        if (version >= 0) name = name.substring(0, version);
        while (name.endsWith(".")) name = name.substring(0, name.length() - 1);
        return name.toUpperCase(Locale.ROOT);
    }

    private static Iso9660Entry findIsoEntry(RandomAccessFile iso, Iso9660Entry directory, String wanted) throws IOException {
        if (!directory.directory()) throw new IOException("ISO path component is not a directory: " + wanted);
        long directoryOffset = Math.multiplyExact(directory.extentLba() + directory.extendedAttributeBlocks(), 2048L);
        long position = 0;
        while (position < directory.size()) {
            iso.seek(directoryOffset + position);
            int recordLength = iso.read();
            if (recordLength < 0) throw new IOException("Unexpected end of ISO9660 directory.");
            if (recordLength == 0) {
                position = ((position / 2048L) + 1L) * 2048L;
                continue;
            }
            if (recordLength < 34 || position + recordLength > directory.size()) {
                throw new IOException("Invalid ISO9660 directory entry length.");
            }
            byte[] record = new byte[recordLength];
            record[0] = (byte) recordLength;
            iso.readFully(record, 1, recordLength - 1);
            int identifierLength = record[32] & 0xFF;
            if (identifierLength > 1 && isoName(record).equalsIgnoreCase(wanted)) return parseIsoRecord(record);
            position += recordLength;
        }
        throw new IOException("Android 17 ISO is missing /lineage/" + wanted + ".");
    }

    private static Path extractIsoFile(Path isoPath, String path, Path destination) throws IOException {
        try (RandomAccessFile iso = new RandomAccessFile(isoPath.toFile(), "r")) {
            if (iso.length() < 17L * 2048L) throw new IOException("The Android 17 ISO is too small to be valid.");
            byte[] descriptor = new byte[2048];
            iso.seek(16L * 2048L);
            iso.readFully(descriptor);
            if ((descriptor[0] & 0xFF) != 1 || descriptor[1] != 'C' || descriptor[2] != 'D'
                    || descriptor[3] != '0' || descriptor[4] != '0' || descriptor[5] != '1') {
                throw new IOException("The image is not a supported ISO9660 disc.");
            }
            int rootLength = descriptor[156] & 0xFF;
            if (rootLength < 34 || 156 + rootLength > descriptor.length) throw new IOException("ISO9660 root directory is invalid.");
            byte[] rootRecord = java.util.Arrays.copyOfRange(descriptor, 156, 156 + rootLength);
            Iso9660Entry current = parseIsoRecord(rootRecord);
            for (String component : path.split("/")) current = findIsoEntry(iso, current, component.toUpperCase(Locale.ROOT));
            if (current.directory()) throw new IOException("Expected a file in the Android 17 ISO: " + path);
            long offset = Math.multiplyExact(current.extentLba() + current.extendedAttributeBlocks(), 2048L);
            long size = current.size();
            if (size <= 0 || offset < 0 || offset + size > iso.length()) throw new IOException("Invalid ISO file extent: " + path);
            if (size > 2L * 1024L * 1024L * 1024L) throw new IOException("Android boot file is unexpectedly large.");

            // Reuse a complete extraction for this exact, SHA-256-verified ISO.
            // Never truncate an existing boot file: Windows may have it memory
            // mapped by a still-running QEMU process from a previous Minecraft
            // session. If the old file is incomplete, write a fresh unique sibling.
            Path outputPath = destination.toAbsolutePath().normalize();
            if (Files.isRegularFile(outputPath) && Files.size(outputPath) == size) return outputPath;
            if (Files.exists(outputPath)) {
                String filename = outputPath.getFileName().toString();
                int extension = filename.lastIndexOf('.');
                String stem = extension > 0 ? filename.substring(0, extension) : filename;
                String suffix = extension > 0 ? filename.substring(extension) : "";
                outputPath = outputPath.resolveSibling(stem + "-" + java.util.UUID.randomUUID() + suffix);
            }
            Files.createDirectories(outputPath.getParent());
            iso.seek(offset);
            try (var output = Files.newOutputStream(outputPath, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[1024 * 1024];
                long remaining = size;
                while (remaining > 0) {
                    int count = iso.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                    if (count < 0) throw new IOException("The ISO ended while extracting " + path + ".");
                    output.write(buffer, 0, count);
                    remaining -= count;
                }
            }
            return outputPath;
        } catch (ArithmeticException exception) {
            throw new IOException("The Android 17 ISO contains an invalid file offset.", exception);
        }
    }

    private static long findGzipCpioOffset(Path initrd) throws IOException {
        List<Long> candidates = new ArrayList<>();
        try (InputStream input = Files.newInputStream(initrd)) {
            int a = input.read(), b = input.read(), c = input.read();
            long offset = 0;
            while (c >= 0) {
                if (a == 0x1F && b == 0x8B && c == 0x08 && candidates.size() < 64) candidates.add(offset);
                a = b; b = c; c = input.read(); offset++;
            }
        }
        for (long candidate : candidates) {
            try (InputStream raw = Files.newInputStream(initrd)) {
                raw.skipNBytes(candidate);
                try (GZIPInputStream gzip = new GZIPInputStream(new java.io.BufferedInputStream(raw))) {
                    byte[] header = new byte[110];
                    readInputFully(gzip, header);
                    String magic = new String(header, 0, 6, java.nio.charset.StandardCharsets.US_ASCII);
                    if ("070701".equals(magic) || "070702".equals(magic)) return candidate;
                }
            } catch (IOException ignored) {
                // A false gzip signature can occur in the microcode prefix.
            }
        }
        throw new IOException("Could not find the Android initrd's compressed CPIO archive.");
    }

    private static void readInputFully(InputStream input, byte[] bytes) throws IOException {
        int offset = 0;
        while (offset < bytes.length) {
            int count = input.read(bytes, offset, bytes.length - offset);
            if (count < 0) throw new IOException("Unexpected end of Android initrd archive.");
            offset += count;
        }
    }

    private static void skipInputFully(InputStream input, long bytes) throws IOException {
        byte[] buffer = new byte[8192];
        long remaining = bytes;
        while (remaining > 0) {
            int count = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (count < 0) throw new IOException("Unexpected end of Android initrd archive.");
            remaining -= count;
        }
    }

    private static long cpioHex(byte[] header, int offset) throws IOException {
        try {
            return Long.parseLong(new String(header, offset, 8, java.nio.charset.StandardCharsets.US_ASCII), 16);
        } catch (NumberFormatException exception) {
            throw new IOException("Invalid CPIO header in Android initrd.", exception);
        }
    }

    private static void skipCpioPadding(InputStream input, long length) throws IOException {
        int padding = (int) ((4 - (length & 3)) & 3);
        skipInputFully(input, padding);
    }

    private static void extractInitrdFile(Path initrd, String wanted, Path destination) throws IOException {
        long gzipOffset = findGzipCpioOffset(initrd);
        try (InputStream raw = Files.newInputStream(initrd)) {
            raw.skipNBytes(gzipOffset);
            try (GZIPInputStream gzip = new GZIPInputStream(new java.io.BufferedInputStream(raw))) {
                while (true) {
                    byte[] header = new byte[110];
                    readInputFully(gzip, header);
                    String magic = new String(header, 0, 6, java.nio.charset.StandardCharsets.US_ASCII);
                    if (!"070701".equals(magic) && !"070702".equals(magic)) {
                        throw new IOException("Invalid newc CPIO entry in Android initrd.");
                    }
                    long size = cpioHex(header, 54);
                    long nameSize = cpioHex(header, 94);
                    if (nameSize < 1 || nameSize > 1024L * 1024L || size > 1024L * 1024L * 1024L) {
                        throw new IOException("Unexpected entry size in Android initrd.");
                    }
                    byte[] nameBytes = new byte[(int) nameSize];
                    readInputFully(gzip, nameBytes);
                    String name = new String(nameBytes, 0, nameBytes.length - 1, java.nio.charset.StandardCharsets.UTF_8);
                    skipCpioPadding(gzip, 110L + nameSize);
                    if ("TRAILER!!!".equals(name)) break;
                    if (wanted.equals(name)) {
                        Files.createDirectories(destination.toAbsolutePath().getParent());
                        try (var output = Files.newOutputStream(destination, StandardOpenOption.CREATE,
                                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                            byte[] buffer = new byte[64 * 1024];
                            long remaining = size;
                            while (remaining > 0) {
                                int count = gzip.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                                if (count < 0) throw new IOException("Truncated Android userdata template.");
                                output.write(buffer, 0, count);
                                remaining -= count;
                            }
                        }
                        return;
                    }
                    skipInputFully(gzip, size);
                    skipCpioPadding(gzip, size);
                }
            }
        }
        throw new IOException("The Android initrd does not contain " + wanted + ".");
    }

    private static String psLiteral(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    private void preparePersistentMedia(Path vhdx, Path iso, Path pcx, long requestedDataBytes) throws Exception {
        Path scriptPath = defaultDataFolder().resolve("prepare-android17-storage.ps1");
        Path logPath = defaultDataFolder().resolve("prepare-android17-storage.log");
        Files.createDirectories(scriptPath.getParent());
        String script = """
                $ErrorActionPreference = 'Stop'
                $ImagePath = %s
                $IsoPath = %s
                $PcxPath = %s
                $LogPath = %s
                $RequestedDataBytes = [long]%d
                $MaximumSizeMb = [long]%d
                $mountedByUs = $false
                try {
                    if (-not (Test-Path -LiteralPath $ImagePath)) {
                        $diskpartFile = Join-Path $env:TEMP ('pocketdroid-vhdx-' + [guid]::NewGuid().ToString('N') + '.txt')
                        $diskpartCommand = 'create vdisk file="' + $ImagePath + '" maximum=' + $MaximumSizeMb + ' type=expandable'
                        [System.IO.File]::WriteAllLines($diskpartFile, @($diskpartCommand, 'exit'), [System.Text.Encoding]::ASCII)
                        $diskpartOutput = & "$env:SystemRoot\\System32\\diskpart.exe" /s $diskpartFile 2>&1
                        $diskpartExitCode = $LASTEXITCODE
                        $diskpartText = ($diskpartOutput | Out-String)
                        Remove-Item -LiteralPath $diskpartFile -Force -ErrorAction SilentlyContinue
                        if ($diskpartExitCode -ne 0 -or $diskpartText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error|error occurred)') {
                            throw ('Windows could not create the expandable VHDX: ' + $diskpartText.Trim())
                        }
                        if (-not (Test-Path -LiteralPath $ImagePath)) {
                            throw ('DiskPart did not create the expected VHDX. Output: ' + $diskpartText.Trim())
                        }
                    }
                    $attributes = [System.IO.File]::GetAttributes($ImagePath)
                    if (($attributes -band [System.IO.FileAttributes]::SparseFile) -ne 0) {
                        throw 'The VHDX is marked as a sparse NTFS file. Windows cannot mount it. Choose a normal, uncompressed folder and retry.'
                    }
                    if (($attributes -band [System.IO.FileAttributes]::Compressed) -ne 0) {
                        throw 'The VHDX is stored in a compressed folder. Move the PocketDroid data folder to an uncompressed drive or folder.'
                    }
                    if (($attributes -band [System.IO.FileAttributes]::Encrypted) -ne 0) {
                        throw 'The VHDX is stored in an EFS-encrypted folder. Move the PocketDroid data folder to a non-encrypted folder.'
                    }
                    # The legacy disk may still be mounted by Windows after an
                    # interrupted setup. Keep the file, but release stale mounts.
                    $LegacyImagePath = $ImagePath.Replace('android17-storage-windows.vhdx', 'android17-storage.vhdx')

                    # Never detach a virtual disk while QEMU is using it.
                    $qemuProcesses = @(Get-CimInstance Win32_Process -Filter "Name = 'qemu-system-x86_64.exe'" -ErrorAction SilentlyContinue)
                    foreach ($qemuProcess in $qemuProcesses) {
                        if ($qemuProcess.CommandLine -and (
                            $qemuProcess.CommandLine.IndexOf($ImagePath, [StringComparison]::OrdinalIgnoreCase) -ge 0 -or
                            $qemuProcess.CommandLine.IndexOf($LegacyImagePath, [StringComparison]::OrdinalIgnoreCase) -ge 0)) {
                            throw 'PocketDroid Android is still running and has the storage disk open. Close Minecraft or use Stop Android VM, then retry Setup.'
                        }
                    }

                    $staleImages = @($ImagePath, $LegacyImagePath) | Select-Object -Unique
                    foreach ($stalePath in $staleImages) {
                        if (-not (Test-Path -LiteralPath $stalePath)) { continue }
                        $staleImage = Get-DiskImage -ImagePath $stalePath -ErrorAction SilentlyContinue
                        if ($staleImage -and $staleImage.Attached) {
                            Dismount-DiskImage -ImagePath $stalePath -ErrorAction Stop | Out-Null
                            $detached = $false
                            for ($attempt = 0; $attempt -lt 20; $attempt++) {
                                $checkImage = Get-DiskImage -ImagePath $stalePath -ErrorAction SilentlyContinue
                                if (-not $checkImage -or -not $checkImage.Attached) {
                                    $detached = $true
                                    break
                                }
                                Start-Sleep -Milliseconds 500
                            }
                            if (-not $detached) {
                                throw ('Windows still has the virtual disk mounted: ' + $stalePath + '. Close File Explorer windows using its drive and retry.')
                            }
                            [System.IO.File]::AppendAllText($LogPath, 'Released stale Windows mount: ' + $stalePath + [Environment]::NewLine)
                        }
                    }

                    Mount-DiskImage -ImagePath $ImagePath -StorageType VHDX -ErrorAction Stop | Out-Null
                    $mountedByUs = $true

                    # Mount-DiskImage can return before the Storage provider has
                    # published the virtual disk. Poll for a valid disk number
                    # before generating any DiskPart SELECT DISK command.
                    $disk = $null
                    $diskNumber = -1
                    for ($attempt = 0; $attempt -lt 30; $attempt++) {
                        try {
                            $image = Get-DiskImage -ImagePath $ImagePath -ErrorAction Stop
                            $candidate = @($image | Get-Disk -ErrorAction Stop) | Select-Object -First 1
                            $candidateNumber = -1
                            if ($null -ne $candidate -and
                                [int]::TryParse([string]$candidate.Number, [ref]$candidateNumber) -and
                                $candidateNumber -ge 0) {
                                $disk = $candidate
                                $diskNumber = $candidateNumber
                                break
                            }
                        } catch {
                            # Storage enumeration can lag behind the mount operation.
                        }
                        Start-Sleep -Milliseconds 500
                    }
                    if ($null -eq $disk -or $diskNumber -lt 0) {
                        throw 'Windows mounted the Android 17 VHDX but did not publish a usable disk number. The VHDX was left unchanged. Close File Explorer windows showing its drive and retry.'
                    }
                    [System.IO.File]::AppendAllText($LogPath, 'Mounted Android 17 VHDX as Windows disk ' + $diskNumber + '.' + [Environment]::NewLine)
                    if ($disk.IsOffline) { Set-Disk -Number $diskNumber -IsOffline $false -ErrorAction Stop }
                    if ($disk.IsReadOnly) { Set-Disk -Number $diskNumber -IsReadOnly $false -ErrorAction Stop }

                    # Use DiskPart as the source of truth for partition discovery.
                    # A new expandable VHDX is RAW and has no partition yet; older
                    # Setup builds stopped before creating one, so recover that case.
                    $usedLetters = @(Get-PSDrive -PSProvider FileSystem | ForEach-Object { $_.Name })
                    $availableLetter = @('R','S','T','U','V','W','X','Y','Z','F','G','H','I','J','K','L','M','N','O','P','Q') |
                        Where-Object { $usedLetters -notcontains $_ } | Select-Object -First 1
                    if (-not $availableLetter) { throw 'No free drive letter is available for Android 17 storage.' }

                    $diskpartExe = Join-Path $env:SystemRoot 'System32\\diskpart.exe'
                    $probeFile = Join-Path $env:TEMP ('pocketdroid-probe-' + [guid]::NewGuid().ToString('N') + '.txt')
                    [System.IO.File]::WriteAllLines($probeFile, @('select disk ' + $diskNumber, 'list partition', 'exit'), [System.Text.Encoding]::ASCII)
                    $probeOutput = & $diskpartExe /s $probeFile 2>&1
                    $probeExitCode = $LASTEXITCODE
                    $probeText = ($probeOutput | Out-String)
                    Remove-Item -LiteralPath $probeFile -Force -ErrorAction SilentlyContinue
                    if ($probeExitCode -ne 0 -or $probeText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error)') {
                        throw ('Windows could not inspect the Android 17 VHDX partitions: ' + $probeText.Trim())
                    }
                    $partitionMatches = [regex]::Matches($probeText, '(?im)^\\s*Partition\\s+(\\d+)\\s+')

                    $partition = Get-Partition -DiskNumber $diskNumber -ErrorAction SilentlyContinue |
                        Where-Object { $_.Size -gt 1048576 } | Select-Object -First 1
                    $driveLetter = if ($partition -and $partition.DriveLetter) { [string]$partition.DriveLetter } else { '' }
                    $partitionNumber = if ($partition) { [int]$partition.PartitionNumber } else { 0 }

                    if ($partitionMatches.Count -eq 0) {
                        # The replacement VHDX is blank or was left RAW by an
                        # earlier attempt. It is safe to partition this Windows-only
                        # replacement; the legacy QEMU disk is never modified.
                        $createCommands = @(
                            'select disk ' + $diskNumber,
                            'attributes disk clear readonly',
                            'online disk'
                        )
                        if ([string]$disk.PartitionStyle -eq 'RAW') { $createCommands += 'convert gpt' }
                        $createCommands += @(
                            'create partition primary',
                            'format fs=exfat unit=131072 quick label=LINEAGE',
                            'assign letter=' + $availableLetter,
                            'exit'
                        )
                        $createFile = Join-Path $env:TEMP ('pocketdroid-create-' + [guid]::NewGuid().ToString('N') + '.txt')
                        [System.IO.File]::WriteAllLines($createFile, $createCommands, [System.Text.Encoding]::ASCII)
                        $createOutput = & $diskpartExe /s $createFile 2>&1
                        $createExitCode = $LASTEXITCODE
                        $createText = ($createOutput | Out-String)
                        Remove-Item -LiteralPath $createFile -Force -ErrorAction SilentlyContinue
                        if ($createExitCode -ne 0 -or $createText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error|error occurred|format failed)') {
                            throw ('Windows could not create the Android 17 data partition: ' + $createText.Trim())
                        }
                        $driveLetter = [string]$availableLetter
                        $partitionNumber = 1
                        [System.IO.File]::AppendAllText($LogPath, 'Created and formatted the Android 17 data partition with DiskPart.' + [Environment]::NewLine)
                    } else {
                        if ($partitionNumber -eq 0) {
                            $partitionNumber = [int]$partitionMatches[0].Groups[1].Value
                        }
                        if ([string]::IsNullOrWhiteSpace($driveLetter)) {
                            $assignFile = Join-Path $env:TEMP ('pocketdroid-assign-' + [guid]::NewGuid().ToString('N') + '.txt')
                            $assignCommands = @(
                                'select disk ' + $diskNumber,
                                'select partition ' + $partitionNumber,
                                'assign letter=' + $availableLetter,
                                'exit'
                            )
                            [System.IO.File]::WriteAllLines($assignFile, $assignCommands, [System.Text.Encoding]::ASCII)
                            $assignOutput = & $diskpartExe /s $assignFile 2>&1
                            $assignExitCode = $LASTEXITCODE
                            $assignText = ($assignOutput | Out-String)
                            Remove-Item -LiteralPath $assignFile -Force -ErrorAction SilentlyContinue
                            if ($assignExitCode -ne 0 -or $assignText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error|error occurred)') {
                                throw ('Windows could not assign a drive letter to Android 17 storage: ' + $assignText.Trim())
                            }
                            $driveLetter = [string]$availableLetter
                        }
                    }

                    $driveRoot = $driveLetter + ':'
                    $volumeRoot = $driveRoot + [char]92
                    $fsInfoOutput = & "$env:SystemRoot\\System32\\fsutil.exe" fsinfo volumeinfo $driveRoot 2>&1
                    $fsInfoExitCode = $LASTEXITCODE
                    $fsInfoText = ($fsInfoOutput | Out-String)
                    if ($fsInfoExitCode -ne 0) {
                        if ($partitionMatches.Count -gt 0 -and $fsInfoText -notmatch '(?i)(does not contain a recognized file system|file system is raw|not formatted|incorrect function)') {
                            throw ('Windows could not read the existing Android 17 filesystem, so it was left untouched. ' + $fsInfoText.Trim())
                        }
                        $formatFile = Join-Path $env:TEMP ('pocketdroid-format-' + [guid]::NewGuid().ToString('N') + '.txt')
                        $formatCommands = @(
                            'select disk ' + $diskNumber,
                            'select partition ' + $partitionNumber,
                            'format fs=exfat unit=131072 quick label=LINEAGE',
                            'exit'
                        )
                        [System.IO.File]::WriteAllLines($formatFile, $formatCommands, [System.Text.Encoding]::ASCII)
                        $formatOutput = & $diskpartExe /s $formatFile 2>&1
                        $formatExitCode = $LASTEXITCODE
                        $formatText = ($formatOutput | Out-String)
                        Remove-Item -LiteralPath $formatFile -Force -ErrorAction SilentlyContinue
                        if ($formatExitCode -ne 0 -or $formatText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error|error occurred|format failed)') {
                            throw ('Windows could not format the Android 17 data partition: ' + $formatText.Trim())
                        }
                    } elseif ($fsInfoText -notmatch '(?im)File System Name\\s*:\\s*exFAT') {
                        throw ('The existing Android 17 storage volume is not exFAT. It was not reformatted to protect your data. ' + $fsInfoText.Trim())
                    }

                    $filesystemReady = $false
                    for ($attempt = 0; $attempt -lt 20; $attempt++) {
                        $fsInfoOutput = & "$env:SystemRoot\\System32\\fsutil.exe" fsinfo volumeinfo $driveRoot 2>&1
                        $fsInfoExitCode = $LASTEXITCODE
                        $fsInfoText = ($fsInfoOutput | Out-String)
                        if ($fsInfoExitCode -eq 0 -and $fsInfoText -match '(?im)File System Name\\s*:\\s*exFAT') {
                            $filesystemReady = $true
                            break
                        }
                        Start-Sleep -Milliseconds 500
                    }
                    if (-not $filesystemReady) {
                        throw ('Windows did not expose the formatted exFAT Android 17 volume at ' + $driveRoot + '. ' + $fsInfoText.Trim())
                    }

                    $persistDirectory = Join-Path $volumeRoot 'LineageOS'
                    New-Item -ItemType Directory -Path $persistDirectory -Force | Out-Null
                    $userdataPath = Join-Path $persistDirectory 'userdata.img'
                    $availableDataBytes = [long]$disk.Size - 1073741824
                    $targetDataBytes = [Math]::Min($RequestedDataBytes, $availableDataBytes)
                    if (-not (Test-Path -LiteralPath $userdataPath)) {
                        $pcx = [System.IO.File]::ReadAllBytes($PcxPath)
                        if ($pcx.Length -lt 16 -or [System.Text.Encoding]::ASCII.GetString($pcx,0,4) -ne 'PCX1') {
                            throw 'The Android 17 persistent-data template is invalid.'
                        }
                        $templateSize = [BitConverter]::ToUInt64($pcx,4)
                        if ($targetDataBytes -lt [long]$templateSize) { throw 'The selected VHDX does not have enough room for Android persistent data.' }
                        $stream = [System.IO.File]::Open($userdataPath,[System.IO.FileMode]::CreateNew,[System.IO.FileAccess]::ReadWrite,[System.IO.FileShare]::None)
                        try {
                            $stream.SetLength($targetDataBytes)
                            $cursor = 12
                            while ($cursor + 12 -le $pcx.Length) {
                                $position = [BitConverter]::ToUInt64($pcx,$cursor); $cursor += 8
                                $length = [BitConverter]::ToUInt32($pcx,$cursor); $cursor += 4
                                if ($length -eq 0) { break }
                                if ($length -gt 1048576 -or $position + $length -gt $templateSize -or $cursor + $length -gt $pcx.Length) {
                                    throw 'The Android 17 persistent-data template has an invalid record.'
                                }
                                $stream.Position = [long]$position
                                $stream.Write($pcx,$cursor,[int]$length)
                                $cursor += [int]$length
                            }
                            $stream.Flush($true)
                        } finally { $stream.Dispose() }
                    } else {
                        $existingLength = (Get-Item -LiteralPath $userdataPath).Length
                        if ($targetDataBytes -gt $existingLength) {
                            $stream = [System.IO.File]::Open($userdataPath,[System.IO.FileMode]::Open,[System.IO.FileAccess]::ReadWrite,[System.IO.FileShare]::None)
                            try { $stream.SetLength($targetDataBytes); $stream.Flush($true) } finally { $stream.Dispose() }
                        }
                    }
                    [System.IO.File]::WriteAllText($LogPath, 'Android 17 ISO and persistent userdata are ready on ' + $volumeRoot)
                } catch {
                    [System.IO.File]::WriteAllText($LogPath, 'ERROR: ' + $_.Exception.Message)
                    if ($mountedByUs) { Dismount-DiskImage -ImagePath $ImagePath -ErrorAction SilentlyContinue }
                    exit 1
                }
                if ($mountedByUs) {
                    Dismount-DiskImage -ImagePath $ImagePath -ErrorAction Stop | Out-Null
                    $detached = $false
                    for ($attempt = 0; $attempt -lt 20; $attempt++) {
                        $checkImage = Get-DiskImage -ImagePath $ImagePath -ErrorAction SilentlyContinue
                        if (-not $checkImage -or -not $checkImage.Attached) {
                            $detached = $true
                            break
                        }
                        Start-Sleep -Milliseconds 500
                    }
                    if (-not $detached) { throw ('Windows did not release the prepared VHDX: ' + $ImagePath) }
                }
                exit 0
                """.formatted(psLiteral(vhdx.toString()), psLiteral(iso.toString()), psLiteral(pcx.toString()),
                psLiteral(logPath.toString()), requestedDataBytes, selectedDiskSizeMb());
        Files.writeString(scriptPath, script, java.nio.charset.StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        Files.deleteIfExists(logPath);

        // Use -EncodedCommand for the elevated child so paths containing spaces,
        // apostrophes or non-ASCII characters cannot be split by Start-Process.
        String childScript = "& " + psLiteral(scriptPath.toString());
        String encodedChildScript = java.util.Base64.getEncoder().encodeToString(
                childScript.getBytes(java.nio.charset.StandardCharsets.UTF_16LE));
        String childArgs = "-NoProfile -ExecutionPolicy Bypass -EncodedCommand " + encodedChildScript;
        String command = "$ErrorActionPreference = 'Stop'; try { "
                + "$child = Start-Process -FilePath 'powershell.exe' -Verb RunAs -Wait -PassThru "
                + "-WindowStyle Hidden -ArgumentList " + psLiteral(childArgs)
                + " -ErrorAction Stop; if ($null -eq $child) { exit 1 }; exit $child.ExitCode "
                + "} catch { [Console]::Error.WriteLine($_.Exception.Message); exit 1 }";
        appendLog("Windows will ask permission to prepare the Android 17 VHDX storage drive.");
        try {
            runCommand(List.of("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", command),
                    Duration.ofMinutes(20), this::appendLog);
        } catch (Exception exception) {
            String scriptDetail = Files.isRegularFile(logPath) ? Files.readString(logPath).trim() : "";
            if (!scriptDetail.isBlank()) appendLog(scriptDetail);
            String detail = scriptDetail.isBlank() ? safeMessage(exception)
                    : scriptDetail + " (" + safeMessage(exception) + ")";
            throw new IOException("Could not prepare Android 17 storage. " + detail
                    + " Approve the Windows permission prompt if one appears.", exception);
        }
        if (Files.isRegularFile(logPath)) appendLog(Files.readString(logPath));
    }

    private void runTask(String title, Task task) {
        setBusy(true, title);
        appendLog(title);
        new SwingWorker<String, String>() {
            @Override
            protected String doInBackground() throws Exception {
                return task.run();
            }

            @Override
            protected void done() {
                try {
                    String result = get();
                    status.setText(result);
                    appendLog(result);
                } catch (Exception exception) {
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    status.setText("Setup stopped: " + safeMessage(cause));
                    appendLog("ERROR: " + safeMessage(cause));
                    showError(safeMessage(cause));
                } finally {
                    setBusy(false, "Ready");
                    refreshQemuStatus();
                    refreshFreeSpace();
                }
            }
        }.execute();
    }

    private void setBusy(boolean busy, String message) {
        for (JButton button : actionButtons) button.setEnabled(!busy);
        progress.setVisible(busy);
        progress.setIndeterminate(busy);
        if (!busy) {
            progress.setIndeterminate(false);
            progress.setValue(0);
        }
        if (message != null && !message.isBlank()) status.setText(message);
    }

    private void refreshQemuStatus() {
        Path qemu = findQemu();
        Path qemuImg = qemu == null ? null : findQemuImg(qemu);
        if (qemu != null && qemuImg != null) {
            qemuStatus.setText("Detected: " + qemu + "  ·  qemu-img ready");
            qemuStatus.setForeground(new java.awt.Color(117, 218, 178));
        } else {
            qemuStatus.setText("Not detected — install QEMU, including qemu-img.");
            qemuStatus.setForeground(new java.awt.Color(239, 183, 118));
        }
    }

    private void refreshFreeSpace() {
        try {
            Path folder = Path.of(folderField.getText().trim());
            Path existing = folder;
            while (existing != null && !Files.exists(existing)) existing = existing.getParent();
            if (existing == null) throw new IOException("No existing parent folder.");
            long free = Files.getFileStore(existing).getUsableSpace();
            freeSpaceStatus.setText("Free on selected drive: " + formatBytes(free)
                    + (free >= RECOMMENDED_FREE_BYTES ? "  ·  enough for the recommended setup" : "  ·  consider freeing more space"));
            freeSpaceStatus.setForeground(free >= RECOMMENDED_FREE_BYTES
                    ? new java.awt.Color(117, 218, 178) : new java.awt.Color(239, 183, 118));
        } catch (Exception exception) {
            freeSpaceStatus.setText("Free space could not be checked yet.");
        }
    }

    private void updateDiskStatus() {
        diskStatus.setText(selectedDiskSize() + " virtual maximum · dynamically expanding VHDX (uses real storage as it grows)");
    }

    private String selectedDiskSize() {
        return switch (diskSize.getSelectedIndex()) {
            case 0 -> "32G";
            case 2 -> "128G";
            case 3 -> "256G";
            default -> "64G";
        };
    }

    private int selectedDiskSizeMb() {
        return switch (diskSize.getSelectedIndex()) {
            case 0 -> 32 * 1024;
            case 2 -> 128 * 1024;
            case 3 -> 256 * 1024;
            default -> 64 * 1024;
        };
    }

    private Path defaultDataFolder() {
        return Path.of(System.getProperty("user.home", "."), ".pocketdroid");
    }


    private Path installQemuAutomatically() throws Exception {
        Path winget = findWinget();
        if (winget != null) {
            appendLog("Trying QEMU installation through winget at " + winget + "…");
            try {
                runCommand(List.of(winget.toString(), "install", "-e", "--id", WINGET_QEMU_ID, "--silent",
                        "--accept-package-agreements", "--accept-source-agreements"),
                        Duration.ofMinutes(15), this::appendLog);
                Path installed = findQemu();
                if (installed != null && findQemuImg(installed) != null) return installed;
                appendLog("winget finished, but QEMU tools were not detected. Switching to the verified installer…");
            } catch (Exception exception) {
                appendLog("winget was unavailable or failed: " + safeMessage(exception));
                appendLog("Switching to the verified official QEMU installer…");
            }
        } else {
            appendLog("winget is not installed. App Installer is not required; using the official QEMU installer instead.");
        }

        Path installer = defaultDataFolder().resolve("downloads").resolve("qemu-w64-setup-20261218.exe");
        if (!hasValidQemuInstaller(installer)) {
            Files.deleteIfExists(installer);
            downloadQemuInstaller(installer);
        } else {
            appendLog("A previously downloaded QEMU installer passed its SHA-512 check.");
        }

        appendLog("Launching the verified QEMU installer silently…");
        runCommand(List.of(installer.toString(), "/S"), Duration.ofMinutes(15), this::appendLog);

        Path installed = findQemu();
        for (int attempt = 0; installed == null && attempt < 15; attempt++) {
            Thread.sleep(1000);
            installed = findQemu();
        }
        if (installed == null) {
            throw new IOException("The QEMU installer finished, but qemu-system-x86_64.exe was not found. Restart Setup and use Detect QEMU.");
        }
        if (findQemuImg(installed) == null) {
            throw new IOException("QEMU was found at " + installed + " but qemu-img.exe is missing. Reinstall QEMU with its tools included.");
        }
        return installed;
    }

    private void downloadQemuInstaller(Path destination) throws Exception {
        Files.createDirectories(destination.getParent());
        long free = Files.getFileStore(destination.getParent()).getUsableSpace();
        if (free < 350L * 1024L * 1024L) {
            throw new IOException("At least 350 MB of free space is needed to download the QEMU installer.");
        }

        Path partial = destination.resolveSibling(destination.getFileName() + ".part");
        Files.deleteIfExists(partial);
        HttpURLConnection connection = (HttpURLConnection) URI.create(QEMU_INSTALLER_URL).toURL().openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(60000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "PocketDroid-Setup/" + VERSION);
        try {
            int response = connection.getResponseCode();
            if (response < 200 || response >= 300) {
                throw new IOException("QEMU download server returned HTTP " + response);
            }
            if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) {
                throw new IOException("QEMU installer download redirected away from HTTPS.");
            }
            long total = connection.getContentLengthLong();
            if (total > 0 && total < MIN_QEMU_INSTALLER_BYTES) {
                throw new IOException("The QEMU download response is too small to be the Windows installer.");
            }

            long downloaded = 0;
            try (InputStream input = connection.getInputStream();
                 var output = Files.newOutputStream(partial, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[1024 * 1024];
                int count;
                long lastUpdate = 0;
                while ((count = input.read(buffer)) >= 0) {
                    if (count == 0) continue;
                    output.write(buffer, 0, count);
                    downloaded += count;
                    if (System.nanoTime() - lastUpdate > 250_000_000L) {
                        long current = downloaded;
                        long length = total;
                        SwingUtilities.invokeLater(() -> {
                            if (length > 0) {
                                progress.setIndeterminate(false);
                                progress.setValue((int) Math.min(100, current * 100 / length));
                            } else {
                                progress.setIndeterminate(true);
                            }
                            status.setText("Downloading QEMU: " + formatBytes(current)
                                    + (length > 0 ? " / " + formatBytes(length) : ""));
                        });
                        lastUpdate = System.nanoTime();
                    }
                }
            }
            if (downloaded < MIN_QEMU_INSTALLER_BYTES) {
                throw new IOException("The downloaded QEMU installer is incomplete ("
                        + formatBytes(downloaded) + ").");
            }
            if (!hasValidQemuInstaller(partial)) {
                throw new IOException("The QEMU installer failed its SHA-512 integrity check. The file will not be run.");
            }
            Files.move(partial, destination, StandardCopyOption.REPLACE_EXISTING);
            appendLog("Downloaded and verified QEMU Windows installer (" + formatBytes(downloaded) + ").");
        } finally {
            connection.disconnect();
            Files.deleteIfExists(partial);
        }
    }

    private static boolean hasValidQemuInstaller(Path installer) throws Exception {
        if (!Files.isRegularFile(installer) || Files.size(installer) < MIN_QEMU_INSTALLER_BYTES) return false;
        MessageDigest digest = MessageDigest.getInstance("SHA-512");
        try (InputStream input = Files.newInputStream(installer)) {
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) {
                if (count > 0) digest.update(buffer, 0, count);
            }
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        return QEMU_INSTALLER_SHA512.equalsIgnoreCase(actual);
    }

    private static Path findQemu() {
        String configured = System.getenv("POCKETDROID_QEMU");
        if (configured != null && !configured.isBlank()) {
            Path path = Path.of(configured);
            if (Files.isRegularFile(path)) return path;
        }
        String programFiles = System.getenv("ProgramFiles");
        List<Path> candidates = new ArrayList<>();
        candidates.add(Path.of("C:/Program Files/qemu/qemu-system-x86_64.exe"));
        candidates.add(Path.of("C:/Program Files/QEMU/qemu-system-x86_64.exe"));
        if (programFiles != null) candidates.add(Path.of(programFiles, "qemu", "qemu-system-x86_64.exe"));
        candidates.add(Path.of(System.getProperty("user.home", "."), "scoop/apps/qemu/current/qemu-system-x86_64.exe"));
        candidates.add(Path.of(System.getProperty("user.home", "."), "AppData/Local/Programs/QEMU/qemu-system-x86_64.exe"));
        for (Path candidate : candidates) if (Files.isRegularFile(candidate)) return candidate;
        return findOnPath("qemu-system-x86_64.exe");
    }

    private static Path findWinget() {
        Path candidate = findOnPath("winget.exe");
        if (candidate == null) candidate = findOnPath("winget");
        if (candidate != null) return candidate;

        List<Path> candidates = new ArrayList<>();
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) {
            candidates.add(Path.of(localAppData, "Microsoft", "WindowsApps", "winget.exe"));
        }
        candidates.add(Path.of(System.getProperty("user.home", "."), "AppData", "Local",
                "Microsoft", "WindowsApps", "winget.exe"));
        for (Path path : candidates) {
            if (Files.isRegularFile(path)) return path;
        }
        return null;
    }

    private static Path findQemuImg(Path qemu) {
        Path sibling = qemu.resolveSibling("qemu-img.exe");
        if (Files.isRegularFile(sibling)) return sibling;
        return findOnPath("qemu-img.exe");
    }

    private static Path findOnPath(String executable) {
        String pathValue = System.getenv("PATH");
        if (pathValue != null) {
            for (String entry : pathValue.split(java.io.File.pathSeparator)) {
                if (entry == null || entry.isBlank()) continue;
                Path candidate = Path.of(entry).resolve(executable);
                if (Files.isRegularFile(candidate)) return candidate;
            }
        }
        return null;
    }

    private static void runCommand(List<String> command, Duration timeout, Consumer<String> output) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        Thread reader = new Thread(() -> {
            try (BufferedReader input = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = input.readLine()) != null) output.accept(line);
            } catch (IOException ignored) {
                // The process exit code is the authoritative result.
            }
        }, "PocketDroid-Setup-Command-Output");
        reader.setDaemon(true);
        reader.start();
        if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            throw new IOException("Command timed out: " + command.get(0));
        }
        reader.join(2000);
        if (process.exitValue() != 0) {
            throw new IOException("Command failed (" + process.exitValue() + "): " + String.join(" ", command));
        }
    }

    private void appendLog(String line) {
        SwingUtilities.invokeLater(() -> {
            log.append(line + System.lineSeparator());
            log.setCaretPosition(log.getDocument().getLength());
        });
    }

    private void openPath(Path path) {
        try {
            Files.createDirectories(path);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(path.toFile());
        } catch (Exception exception) {
            showError(safeMessage(exception));
        }
    }

    private void openUrl(String url) {
        try {
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception exception) {
            showError(safeMessage(exception));
        }
    }

    private void showInfo(String message) {
        JOptionPane.showMessageDialog(frame, message, "PocketDroid Setup", JOptionPane.INFORMATION_MESSAGE);
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(frame, message, "PocketDroid Setup", JOptionPane.ERROR_MESSAGE);
    }

    private static String safeMessage(Throwable exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    private static String formatBytes(long bytes) {
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 1) return String.format(Locale.ROOT, "%.1f GB", gb);
        return String.format(Locale.ROOT, "%.0f MB", bytes / (1024.0 * 1024.0));
    }

    @FunctionalInterface
    private interface Task {
        String run() throws Exception;
    }
}
) {
                                $disk = $candidate
                                break
                            }
                        } catch {
                            # Storage enumeration can lag behind the mount operation.
                        }
                        Start-Sleep -Milliseconds 500
                    }
                    if ($null -eq $disk -or $null -eq $diskNumber -or [string]$diskNumber -notmatch '^\d+

                    # Use DiskPart as the source of truth for partition discovery.
                    # A new expandable VHDX is RAW and has no partition yet; older
                    # Setup builds stopped before creating one, so recover that case.
                    $usedLetters = @(Get-PSDrive -PSProvider FileSystem | ForEach-Object { $_.Name })
                    $availableLetter = @('R','S','T','U','V','W','X','Y','Z','F','G','H','I','J','K','L','M','N','O','P','Q') |
                        Where-Object { $usedLetters -notcontains $_ } | Select-Object -First 1
                    if (-not $availableLetter) { throw 'No free drive letter is available for Android 17 storage.' }

                    $diskpartExe = Join-Path $env:SystemRoot 'System32\\diskpart.exe'
                    $probeFile = Join-Path $env:TEMP ('pocketdroid-probe-' + [guid]::NewGuid().ToString('N') + '.txt')
                    [System.IO.File]::WriteAllLines($probeFile, @('select disk ' + $diskNumber, 'list partition', 'exit'), [System.Text.Encoding]::ASCII)
                    $probeOutput = & $diskpartExe /s $probeFile 2>&1
                    $probeExitCode = $LASTEXITCODE
                    $probeText = ($probeOutput | Out-String)
                    Remove-Item -LiteralPath $probeFile -Force -ErrorAction SilentlyContinue
                    if ($probeExitCode -ne 0 -or $probeText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error)') {
                        throw ('Windows could not inspect the Android 17 VHDX partitions: ' + $probeText.Trim())
                    }
                    $partitionMatches = [regex]::Matches($probeText, '(?im)^\\s*Partition\\s+(\\d+)\\s+')

                    $partition = Get-Partition -DiskNumber $diskNumber -ErrorAction SilentlyContinue |
                        Where-Object { $_.Size -gt 1048576 } | Select-Object -First 1
                    $driveLetter = if ($partition -and $partition.DriveLetter) { [string]$partition.DriveLetter } else { '' }
                    $partitionNumber = if ($partition) { [int]$partition.PartitionNumber } else { 0 }

                    if ($partitionMatches.Count -eq 0) {
                        # The replacement VHDX is blank or was left RAW by an
                        # earlier attempt. It is safe to partition this Windows-only
                        # replacement; the legacy QEMU disk is never modified.
                        $createCommands = @(
                            'select disk ' + $diskNumber,
                            'attributes disk clear readonly',
                            'online disk'
                        )
                        if ([string]$disk.PartitionStyle -eq 'RAW') { $createCommands += 'convert gpt' }
                        $createCommands += @(
                            'create partition primary',
                            'format fs=exfat unit=131072 quick label=LINEAGE',
                            'assign letter=' + $availableLetter,
                            'exit'
                        )
                        $createFile = Join-Path $env:TEMP ('pocketdroid-create-' + [guid]::NewGuid().ToString('N') + '.txt')
                        [System.IO.File]::WriteAllLines($createFile, $createCommands, [System.Text.Encoding]::ASCII)
                        $createOutput = & $diskpartExe /s $createFile 2>&1
                        $createExitCode = $LASTEXITCODE
                        $createText = ($createOutput | Out-String)
                        Remove-Item -LiteralPath $createFile -Force -ErrorAction SilentlyContinue
                        if ($createExitCode -ne 0 -or $createText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error|error occurred|format failed)') {
                            throw ('Windows could not create the Android 17 data partition: ' + $createText.Trim())
                        }
                        $driveLetter = [string]$availableLetter
                        $partitionNumber = 1
                        [System.IO.File]::AppendAllText($LogPath, 'Created and formatted the Android 17 data partition with DiskPart.' + [Environment]::NewLine)
                    } else {
                        if ($partitionNumber -eq 0) {
                            $partitionNumber = [int]$partitionMatches[0].Groups[1].Value
                        }
                        if ([string]::IsNullOrWhiteSpace($driveLetter)) {
                            $assignFile = Join-Path $env:TEMP ('pocketdroid-assign-' + [guid]::NewGuid().ToString('N') + '.txt')
                            $assignCommands = @(
                                'select disk ' + $diskNumber,
                                'select partition ' + $partitionNumber,
                                'assign letter=' + $availableLetter,
                                'exit'
                            )
                            [System.IO.File]::WriteAllLines($assignFile, $assignCommands, [System.Text.Encoding]::ASCII)
                            $assignOutput = & $diskpartExe /s $assignFile 2>&1
                            $assignExitCode = $LASTEXITCODE
                            $assignText = ($assignOutput | Out-String)
                            Remove-Item -LiteralPath $assignFile -Force -ErrorAction SilentlyContinue
                            if ($assignExitCode -ne 0 -or $assignText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error|error occurred)') {
                                throw ('Windows could not assign a drive letter to Android 17 storage: ' + $assignText.Trim())
                            }
                            $driveLetter = [string]$availableLetter
                        }
                    }

                    $driveRoot = $driveLetter + ':'
                    $volumeRoot = $driveRoot + [char]92
                    $fsInfoOutput = & "$env:SystemRoot\\System32\\fsutil.exe" fsinfo volumeinfo $driveRoot 2>&1
                    $fsInfoExitCode = $LASTEXITCODE
                    $fsInfoText = ($fsInfoOutput | Out-String)
                    if ($fsInfoExitCode -ne 0) {
                        if ($partitionMatches.Count -gt 0 -and $fsInfoText -notmatch '(?i)(does not contain a recognized file system|file system is raw|not formatted|incorrect function)') {
                            throw ('Windows could not read the existing Android 17 filesystem, so it was left untouched. ' + $fsInfoText.Trim())
                        }
                        $formatFile = Join-Path $env:TEMP ('pocketdroid-format-' + [guid]::NewGuid().ToString('N') + '.txt')
                        $formatCommands = @(
                            'select disk ' + $diskNumber,
                            'select partition ' + $partitionNumber,
                            'format fs=exfat unit=131072 quick label=LINEAGE',
                            'exit'
                        )
                        [System.IO.File]::WriteAllLines($formatFile, $formatCommands, [System.Text.Encoding]::ASCII)
                        $formatOutput = & $diskpartExe /s $formatFile 2>&1
                        $formatExitCode = $LASTEXITCODE
                        $formatText = ($formatOutput | Out-String)
                        Remove-Item -LiteralPath $formatFile -Force -ErrorAction SilentlyContinue
                        if ($formatExitCode -ne 0 -or $formatText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error|error occurred|format failed)') {
                            throw ('Windows could not format the Android 17 data partition: ' + $formatText.Trim())
                        }
                    } elseif ($fsInfoText -notmatch '(?im)File System Name\\s*:\\s*exFAT') {
                        throw ('The existing Android 17 storage volume is not exFAT. It was not reformatted to protect your data. ' + $fsInfoText.Trim())
                    }

                    $filesystemReady = $false
                    for ($attempt = 0; $attempt -lt 20; $attempt++) {
                        $fsInfoOutput = & "$env:SystemRoot\\System32\\fsutil.exe" fsinfo volumeinfo $driveRoot 2>&1
                        $fsInfoExitCode = $LASTEXITCODE
                        $fsInfoText = ($fsInfoOutput | Out-String)
                        if ($fsInfoExitCode -eq 0 -and $fsInfoText -match '(?im)File System Name\\s*:\\s*exFAT') {
                            $filesystemReady = $true
                            break
                        }
                        Start-Sleep -Milliseconds 500
                    }
                    if (-not $filesystemReady) {
                        throw ('Windows did not expose the formatted exFAT Android 17 volume at ' + $driveRoot + '. ' + $fsInfoText.Trim())
                    }

                    $persistDirectory = Join-Path $volumeRoot 'LineageOS'
                    New-Item -ItemType Directory -Path $persistDirectory -Force | Out-Null
                    $userdataPath = Join-Path $persistDirectory 'userdata.img'
                    $availableDataBytes = [long]$disk.Size - 1073741824
                    $targetDataBytes = [Math]::Min($RequestedDataBytes, $availableDataBytes)
                    if (-not (Test-Path -LiteralPath $userdataPath)) {
                        $pcx = [System.IO.File]::ReadAllBytes($PcxPath)
                        if ($pcx.Length -lt 16 -or [System.Text.Encoding]::ASCII.GetString($pcx,0,4) -ne 'PCX1') {
                            throw 'The Android 17 persistent-data template is invalid.'
                        }
                        $templateSize = [BitConverter]::ToUInt64($pcx,4)
                        if ($targetDataBytes -lt [long]$templateSize) { throw 'The selected VHDX does not have enough room for Android persistent data.' }
                        $stream = [System.IO.File]::Open($userdataPath,[System.IO.FileMode]::CreateNew,[System.IO.FileAccess]::ReadWrite,[System.IO.FileShare]::None)
                        try {
                            $stream.SetLength($targetDataBytes)
                            $cursor = 12
                            while ($cursor + 12 -le $pcx.Length) {
                                $position = [BitConverter]::ToUInt64($pcx,$cursor); $cursor += 8
                                $length = [BitConverter]::ToUInt32($pcx,$cursor); $cursor += 4
                                if ($length -eq 0) { break }
                                if ($length -gt 1048576 -or $position + $length -gt $templateSize -or $cursor + $length -gt $pcx.Length) {
                                    throw 'The Android 17 persistent-data template has an invalid record.'
                                }
                                $stream.Position = [long]$position
                                $stream.Write($pcx,$cursor,[int]$length)
                                $cursor += [int]$length
                            }
                            $stream.Flush($true)
                        } finally { $stream.Dispose() }
                    } else {
                        $existingLength = (Get-Item -LiteralPath $userdataPath).Length
                        if ($targetDataBytes -gt $existingLength) {
                            $stream = [System.IO.File]::Open($userdataPath,[System.IO.FileMode]::Open,[System.IO.FileAccess]::ReadWrite,[System.IO.FileShare]::None)
                            try { $stream.SetLength($targetDataBytes); $stream.Flush($true) } finally { $stream.Dispose() }
                        }
                    }
                    [System.IO.File]::WriteAllText($LogPath, 'Android 17 ISO and persistent userdata are ready on ' + $volumeRoot)
                } catch {
                    [System.IO.File]::WriteAllText($LogPath, 'ERROR: ' + $_.Exception.Message)
                    if ($mountedByUs) { Dismount-DiskImage -ImagePath $ImagePath -ErrorAction SilentlyContinue }
                    exit 1
                }
                if ($mountedByUs) {
                    Dismount-DiskImage -ImagePath $ImagePath -ErrorAction Stop | Out-Null
                    $detached = $false
                    for ($attempt = 0; $attempt -lt 20; $attempt++) {
                        $checkImage = Get-DiskImage -ImagePath $ImagePath -ErrorAction SilentlyContinue
                        if (-not $checkImage -or -not $checkImage.Attached) {
                            $detached = $true
                            break
                        }
                        Start-Sleep -Milliseconds 500
                    }
                    if (-not $detached) { throw ('Windows did not release the prepared VHDX: ' + $ImagePath) }
                }
                exit 0
                """.formatted(psLiteral(vhdx.toString()), psLiteral(iso.toString()), psLiteral(pcx.toString()),
                psLiteral(logPath.toString()), requestedDataBytes, selectedDiskSizeMb());
        Files.writeString(scriptPath, script, java.nio.charset.StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        Files.deleteIfExists(logPath);

        // Use -EncodedCommand for the elevated child so paths containing spaces,
        // apostrophes or non-ASCII characters cannot be split by Start-Process.
        String childScript = "& " + psLiteral(scriptPath.toString());
        String encodedChildScript = java.util.Base64.getEncoder().encodeToString(
                childScript.getBytes(java.nio.charset.StandardCharsets.UTF_16LE));
        String childArgs = "-NoProfile -ExecutionPolicy Bypass -EncodedCommand " + encodedChildScript;
        String command = "$ErrorActionPreference = 'Stop'; try { "
                + "$child = Start-Process -FilePath 'powershell.exe' -Verb RunAs -Wait -PassThru "
                + "-WindowStyle Hidden -ArgumentList " + psLiteral(childArgs)
                + " -ErrorAction Stop; if ($null -eq $child) { exit 1 }; exit $child.ExitCode "
                + "} catch { [Console]::Error.WriteLine($_.Exception.Message); exit 1 }";
        appendLog("Windows will ask permission to prepare the Android 17 VHDX storage drive.");
        try {
            runCommand(List.of("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", command),
                    Duration.ofMinutes(20), this::appendLog);
        } catch (Exception exception) {
            String scriptDetail = Files.isRegularFile(logPath) ? Files.readString(logPath).trim() : "";
            if (!scriptDetail.isBlank()) appendLog(scriptDetail);
            String detail = scriptDetail.isBlank() ? safeMessage(exception)
                    : scriptDetail + " (" + safeMessage(exception) + ")";
            throw new IOException("Could not prepare Android 17 storage. " + detail
                    + " Approve the Windows permission prompt if one appears.", exception);
        }
        if (Files.isRegularFile(logPath)) appendLog(Files.readString(logPath));
    }

    private void runTask(String title, Task task) {
        setBusy(true, title);
        appendLog(title);
        new SwingWorker<String, String>() {
            @Override
            protected String doInBackground() throws Exception {
                return task.run();
            }

            @Override
            protected void done() {
                try {
                    String result = get();
                    status.setText(result);
                    appendLog(result);
                } catch (Exception exception) {
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    status.setText("Setup stopped: " + safeMessage(cause));
                    appendLog("ERROR: " + safeMessage(cause));
                    showError(safeMessage(cause));
                } finally {
                    setBusy(false, "Ready");
                    refreshQemuStatus();
                    refreshFreeSpace();
                }
            }
        }.execute();
    }

    private void setBusy(boolean busy, String message) {
        for (JButton button : actionButtons) button.setEnabled(!busy);
        progress.setVisible(busy);
        progress.setIndeterminate(busy);
        if (!busy) {
            progress.setIndeterminate(false);
            progress.setValue(0);
        }
        if (message != null && !message.isBlank()) status.setText(message);
    }

    private void refreshQemuStatus() {
        Path qemu = findQemu();
        Path qemuImg = qemu == null ? null : findQemuImg(qemu);
        if (qemu != null && qemuImg != null) {
            qemuStatus.setText("Detected: " + qemu + "  ·  qemu-img ready");
            qemuStatus.setForeground(new java.awt.Color(117, 218, 178));
        } else {
            qemuStatus.setText("Not detected — install QEMU, including qemu-img.");
            qemuStatus.setForeground(new java.awt.Color(239, 183, 118));
        }
    }

    private void refreshFreeSpace() {
        try {
            Path folder = Path.of(folderField.getText().trim());
            Path existing = folder;
            while (existing != null && !Files.exists(existing)) existing = existing.getParent();
            if (existing == null) throw new IOException("No existing parent folder.");
            long free = Files.getFileStore(existing).getUsableSpace();
            freeSpaceStatus.setText("Free on selected drive: " + formatBytes(free)
                    + (free >= RECOMMENDED_FREE_BYTES ? "  ·  enough for the recommended setup" : "  ·  consider freeing more space"));
            freeSpaceStatus.setForeground(free >= RECOMMENDED_FREE_BYTES
                    ? new java.awt.Color(117, 218, 178) : new java.awt.Color(239, 183, 118));
        } catch (Exception exception) {
            freeSpaceStatus.setText("Free space could not be checked yet.");
        }
    }

    private void updateDiskStatus() {
        diskStatus.setText(selectedDiskSize() + " virtual maximum · dynamically expanding VHDX (uses real storage as it grows)");
    }

    private String selectedDiskSize() {
        return switch (diskSize.getSelectedIndex()) {
            case 0 -> "32G";
            case 2 -> "128G";
            case 3 -> "256G";
            default -> "64G";
        };
    }

    private int selectedDiskSizeMb() {
        return switch (diskSize.getSelectedIndex()) {
            case 0 -> 32 * 1024;
            case 2 -> 128 * 1024;
            case 3 -> 256 * 1024;
            default -> 64 * 1024;
        };
    }

    private Path defaultDataFolder() {
        return Path.of(System.getProperty("user.home", "."), ".pocketdroid");
    }


    private Path installQemuAutomatically() throws Exception {
        Path winget = findWinget();
        if (winget != null) {
            appendLog("Trying QEMU installation through winget at " + winget + "…");
            try {
                runCommand(List.of(winget.toString(), "install", "-e", "--id", WINGET_QEMU_ID, "--silent",
                        "--accept-package-agreements", "--accept-source-agreements"),
                        Duration.ofMinutes(15), this::appendLog);
                Path installed = findQemu();
                if (installed != null && findQemuImg(installed) != null) return installed;
                appendLog("winget finished, but QEMU tools were not detected. Switching to the verified installer…");
            } catch (Exception exception) {
                appendLog("winget was unavailable or failed: " + safeMessage(exception));
                appendLog("Switching to the verified official QEMU installer…");
            }
        } else {
            appendLog("winget is not installed. App Installer is not required; using the official QEMU installer instead.");
        }

        Path installer = defaultDataFolder().resolve("downloads").resolve("qemu-w64-setup-20261218.exe");
        if (!hasValidQemuInstaller(installer)) {
            Files.deleteIfExists(installer);
            downloadQemuInstaller(installer);
        } else {
            appendLog("A previously downloaded QEMU installer passed its SHA-512 check.");
        }

        appendLog("Launching the verified QEMU installer silently…");
        runCommand(List.of(installer.toString(), "/S"), Duration.ofMinutes(15), this::appendLog);

        Path installed = findQemu();
        for (int attempt = 0; installed == null && attempt < 15; attempt++) {
            Thread.sleep(1000);
            installed = findQemu();
        }
        if (installed == null) {
            throw new IOException("The QEMU installer finished, but qemu-system-x86_64.exe was not found. Restart Setup and use Detect QEMU.");
        }
        if (findQemuImg(installed) == null) {
            throw new IOException("QEMU was found at " + installed + " but qemu-img.exe is missing. Reinstall QEMU with its tools included.");
        }
        return installed;
    }

    private void downloadQemuInstaller(Path destination) throws Exception {
        Files.createDirectories(destination.getParent());
        long free = Files.getFileStore(destination.getParent()).getUsableSpace();
        if (free < 350L * 1024L * 1024L) {
            throw new IOException("At least 350 MB of free space is needed to download the QEMU installer.");
        }

        Path partial = destination.resolveSibling(destination.getFileName() + ".part");
        Files.deleteIfExists(partial);
        HttpURLConnection connection = (HttpURLConnection) URI.create(QEMU_INSTALLER_URL).toURL().openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(60000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "PocketDroid-Setup/" + VERSION);
        try {
            int response = connection.getResponseCode();
            if (response < 200 || response >= 300) {
                throw new IOException("QEMU download server returned HTTP " + response);
            }
            if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) {
                throw new IOException("QEMU installer download redirected away from HTTPS.");
            }
            long total = connection.getContentLengthLong();
            if (total > 0 && total < MIN_QEMU_INSTALLER_BYTES) {
                throw new IOException("The QEMU download response is too small to be the Windows installer.");
            }

            long downloaded = 0;
            try (InputStream input = connection.getInputStream();
                 var output = Files.newOutputStream(partial, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[1024 * 1024];
                int count;
                long lastUpdate = 0;
                while ((count = input.read(buffer)) >= 0) {
                    if (count == 0) continue;
                    output.write(buffer, 0, count);
                    downloaded += count;
                    if (System.nanoTime() - lastUpdate > 250_000_000L) {
                        long current = downloaded;
                        long length = total;
                        SwingUtilities.invokeLater(() -> {
                            if (length > 0) {
                                progress.setIndeterminate(false);
                                progress.setValue((int) Math.min(100, current * 100 / length));
                            } else {
                                progress.setIndeterminate(true);
                            }
                            status.setText("Downloading QEMU: " + formatBytes(current)
                                    + (length > 0 ? " / " + formatBytes(length) : ""));
                        });
                        lastUpdate = System.nanoTime();
                    }
                }
            }
            if (downloaded < MIN_QEMU_INSTALLER_BYTES) {
                throw new IOException("The downloaded QEMU installer is incomplete ("
                        + formatBytes(downloaded) + ").");
            }
            if (!hasValidQemuInstaller(partial)) {
                throw new IOException("The QEMU installer failed its SHA-512 integrity check. The file will not be run.");
            }
            Files.move(partial, destination, StandardCopyOption.REPLACE_EXISTING);
            appendLog("Downloaded and verified QEMU Windows installer (" + formatBytes(downloaded) + ").");
        } finally {
            connection.disconnect();
            Files.deleteIfExists(partial);
        }
    }

    private static boolean hasValidQemuInstaller(Path installer) throws Exception {
        if (!Files.isRegularFile(installer) || Files.size(installer) < MIN_QEMU_INSTALLER_BYTES) return false;
        MessageDigest digest = MessageDigest.getInstance("SHA-512");
        try (InputStream input = Files.newInputStream(installer)) {
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) {
                if (count > 0) digest.update(buffer, 0, count);
            }
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        return QEMU_INSTALLER_SHA512.equalsIgnoreCase(actual);
    }

    private static Path findQemu() {
        String configured = System.getenv("POCKETDROID_QEMU");
        if (configured != null && !configured.isBlank()) {
            Path path = Path.of(configured);
            if (Files.isRegularFile(path)) return path;
        }
        String programFiles = System.getenv("ProgramFiles");
        List<Path> candidates = new ArrayList<>();
        candidates.add(Path.of("C:/Program Files/qemu/qemu-system-x86_64.exe"));
        candidates.add(Path.of("C:/Program Files/QEMU/qemu-system-x86_64.exe"));
        if (programFiles != null) candidates.add(Path.of(programFiles, "qemu", "qemu-system-x86_64.exe"));
        candidates.add(Path.of(System.getProperty("user.home", "."), "scoop/apps/qemu/current/qemu-system-x86_64.exe"));
        candidates.add(Path.of(System.getProperty("user.home", "."), "AppData/Local/Programs/QEMU/qemu-system-x86_64.exe"));
        for (Path candidate : candidates) if (Files.isRegularFile(candidate)) return candidate;
        return findOnPath("qemu-system-x86_64.exe");
    }

    private static Path findWinget() {
        Path candidate = findOnPath("winget.exe");
        if (candidate == null) candidate = findOnPath("winget");
        if (candidate != null) return candidate;

        List<Path> candidates = new ArrayList<>();
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) {
            candidates.add(Path.of(localAppData, "Microsoft", "WindowsApps", "winget.exe"));
        }
        candidates.add(Path.of(System.getProperty("user.home", "."), "AppData", "Local",
                "Microsoft", "WindowsApps", "winget.exe"));
        for (Path path : candidates) {
            if (Files.isRegularFile(path)) return path;
        }
        return null;
    }

    private static Path findQemuImg(Path qemu) {
        Path sibling = qemu.resolveSibling("qemu-img.exe");
        if (Files.isRegularFile(sibling)) return sibling;
        return findOnPath("qemu-img.exe");
    }

    private static Path findOnPath(String executable) {
        String pathValue = System.getenv("PATH");
        if (pathValue != null) {
            for (String entry : pathValue.split(java.io.File.pathSeparator)) {
                if (entry == null || entry.isBlank()) continue;
                Path candidate = Path.of(entry).resolve(executable);
                if (Files.isRegularFile(candidate)) return candidate;
            }
        }
        return null;
    }

    private static void runCommand(List<String> command, Duration timeout, Consumer<String> output) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        Thread reader = new Thread(() -> {
            try (BufferedReader input = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = input.readLine()) != null) output.accept(line);
            } catch (IOException ignored) {
                // The process exit code is the authoritative result.
            }
        }, "PocketDroid-Setup-Command-Output");
        reader.setDaemon(true);
        reader.start();
        if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            throw new IOException("Command timed out: " + command.get(0));
        }
        reader.join(2000);
        if (process.exitValue() != 0) {
            throw new IOException("Command failed (" + process.exitValue() + "): " + String.join(" ", command));
        }
    }

    private void appendLog(String line) {
        SwingUtilities.invokeLater(() -> {
            log.append(line + System.lineSeparator());
            log.setCaretPosition(log.getDocument().getLength());
        });
    }

    private void openPath(Path path) {
        try {
            Files.createDirectories(path);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(path.toFile());
        } catch (Exception exception) {
            showError(safeMessage(exception));
        }
    }

    private void openUrl(String url) {
        try {
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception exception) {
            showError(safeMessage(exception));
        }
    }

    private void showInfo(String message) {
        JOptionPane.showMessageDialog(frame, message, "PocketDroid Setup", JOptionPane.INFORMATION_MESSAGE);
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(frame, message, "PocketDroid Setup", JOptionPane.ERROR_MESSAGE);
    }

    private static String safeMessage(Throwable exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    private static String formatBytes(long bytes) {
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 1) return String.format(Locale.ROOT, "%.1f GB", gb);
        return String.format(Locale.ROOT, "%.0f MB", bytes / (1024.0 * 1024.0));
    }

    @FunctionalInterface
    private interface Task {
        String run() throws Exception;
    }
}
) {
                        throw 'Windows mounted the Android 17 VHDX but did not publish a usable disk number. The VHDX was left unchanged. Close File Explorer windows showing its drive and retry.'
                    }
                    $diskNumber = [int]$diskNumber
                    [System.IO.File]::AppendAllText($LogPath, 'Mounted Android 17 VHDX as Windows disk ' + $diskNumber + '.' + [Environment]::NewLine)
                    if ($disk.IsOffline) { Set-Disk -Number $diskNumber -IsOffline $false -ErrorAction Stop }
                    if ($disk.IsReadOnly) { Set-Disk -Number $diskNumber -IsReadOnly $false -ErrorAction Stop }

                    # Use DiskPart as the source of truth for partition discovery.
                    # A new expandable VHDX is RAW and has no partition yet; older
                    # Setup builds stopped before creating one, so recover that case.
                    $usedLetters = @(Get-PSDrive -PSProvider FileSystem | ForEach-Object { $_.Name })
                    $availableLetter = @('R','S','T','U','V','W','X','Y','Z','F','G','H','I','J','K','L','M','N','O','P','Q') |
                        Where-Object { $usedLetters -notcontains $_ } | Select-Object -First 1
                    if (-not $availableLetter) { throw 'No free drive letter is available for Android 17 storage.' }

                    $diskpartExe = Join-Path $env:SystemRoot 'System32\\diskpart.exe'
                    $probeFile = Join-Path $env:TEMP ('pocketdroid-probe-' + [guid]::NewGuid().ToString('N') + '.txt')
                    [System.IO.File]::WriteAllLines($probeFile, @('select disk ' + $diskNumber, 'list partition', 'exit'), [System.Text.Encoding]::ASCII)
                    $probeOutput = & $diskpartExe /s $probeFile 2>&1
                    $probeExitCode = $LASTEXITCODE
                    $probeText = ($probeOutput | Out-String)
                    Remove-Item -LiteralPath $probeFile -Force -ErrorAction SilentlyContinue
                    if ($probeExitCode -ne 0 -or $probeText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error)') {
                        throw ('Windows could not inspect the Android 17 VHDX partitions: ' + $probeText.Trim())
                    }
                    $partitionMatches = [regex]::Matches($probeText, '(?im)^\\s*Partition\\s+(\\d+)\\s+')

                    $partition = Get-Partition -DiskNumber $diskNumber -ErrorAction SilentlyContinue |
                        Where-Object { $_.Size -gt 1048576 } | Select-Object -First 1
                    $driveLetter = if ($partition -and $partition.DriveLetter) { [string]$partition.DriveLetter } else { '' }
                    $partitionNumber = if ($partition) { [int]$partition.PartitionNumber } else { 0 }

                    if ($partitionMatches.Count -eq 0) {
                        # The replacement VHDX is blank or was left RAW by an
                        # earlier attempt. It is safe to partition this Windows-only
                        # replacement; the legacy QEMU disk is never modified.
                        $createCommands = @(
                            'select disk ' + $diskNumber,
                            'attributes disk clear readonly',
                            'online disk'
                        )
                        if ([string]$disk.PartitionStyle -eq 'RAW') { $createCommands += 'convert gpt' }
                        $createCommands += @(
                            'create partition primary',
                            'format fs=exfat unit=131072 quick label=LINEAGE',
                            'assign letter=' + $availableLetter,
                            'exit'
                        )
                        $createFile = Join-Path $env:TEMP ('pocketdroid-create-' + [guid]::NewGuid().ToString('N') + '.txt')
                        [System.IO.File]::WriteAllLines($createFile, $createCommands, [System.Text.Encoding]::ASCII)
                        $createOutput = & $diskpartExe /s $createFile 2>&1
                        $createExitCode = $LASTEXITCODE
                        $createText = ($createOutput | Out-String)
                        Remove-Item -LiteralPath $createFile -Force -ErrorAction SilentlyContinue
                        if ($createExitCode -ne 0 -or $createText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error|error occurred|format failed)') {
                            throw ('Windows could not create the Android 17 data partition: ' + $createText.Trim())
                        }
                        $driveLetter = [string]$availableLetter
                        $partitionNumber = 1
                        [System.IO.File]::AppendAllText($LogPath, 'Created and formatted the Android 17 data partition with DiskPart.' + [Environment]::NewLine)
                    } else {
                        if ($partitionNumber -eq 0) {
                            $partitionNumber = [int]$partitionMatches[0].Groups[1].Value
                        }
                        if ([string]::IsNullOrWhiteSpace($driveLetter)) {
                            $assignFile = Join-Path $env:TEMP ('pocketdroid-assign-' + [guid]::NewGuid().ToString('N') + '.txt')
                            $assignCommands = @(
                                'select disk ' + $diskNumber,
                                'select partition ' + $partitionNumber,
                                'assign letter=' + $availableLetter,
                                'exit'
                            )
                            [System.IO.File]::WriteAllLines($assignFile, $assignCommands, [System.Text.Encoding]::ASCII)
                            $assignOutput = & $diskpartExe /s $assignFile 2>&1
                            $assignExitCode = $LASTEXITCODE
                            $assignText = ($assignOutput | Out-String)
                            Remove-Item -LiteralPath $assignFile -Force -ErrorAction SilentlyContinue
                            if ($assignExitCode -ne 0 -or $assignText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error|error occurred)') {
                                throw ('Windows could not assign a drive letter to Android 17 storage: ' + $assignText.Trim())
                            }
                            $driveLetter = [string]$availableLetter
                        }
                    }

                    $driveRoot = $driveLetter + ':'
                    $volumeRoot = $driveRoot + [char]92
                    $fsInfoOutput = & "$env:SystemRoot\\System32\\fsutil.exe" fsinfo volumeinfo $driveRoot 2>&1
                    $fsInfoExitCode = $LASTEXITCODE
                    $fsInfoText = ($fsInfoOutput | Out-String)
                    if ($fsInfoExitCode -ne 0) {
                        if ($partitionMatches.Count -gt 0 -and $fsInfoText -notmatch '(?i)(does not contain a recognized file system|file system is raw|not formatted|incorrect function)') {
                            throw ('Windows could not read the existing Android 17 filesystem, so it was left untouched. ' + $fsInfoText.Trim())
                        }
                        $formatFile = Join-Path $env:TEMP ('pocketdroid-format-' + [guid]::NewGuid().ToString('N') + '.txt')
                        $formatCommands = @(
                            'select disk ' + $diskNumber,
                            'select partition ' + $partitionNumber,
                            'format fs=exfat unit=131072 quick label=LINEAGE',
                            'exit'
                        )
                        [System.IO.File]::WriteAllLines($formatFile, $formatCommands, [System.Text.Encoding]::ASCII)
                        $formatOutput = & $diskpartExe /s $formatFile 2>&1
                        $formatExitCode = $LASTEXITCODE
                        $formatText = ($formatOutput | Out-String)
                        Remove-Item -LiteralPath $formatFile -Force -ErrorAction SilentlyContinue
                        if ($formatExitCode -ne 0 -or $formatText -match '(?i)(DiskPart has encountered an error|Virtual Disk Service error|error occurred|format failed)') {
                            throw ('Windows could not format the Android 17 data partition: ' + $formatText.Trim())
                        }
                    } elseif ($fsInfoText -notmatch '(?im)File System Name\\s*:\\s*exFAT') {
                        throw ('The existing Android 17 storage volume is not exFAT. It was not reformatted to protect your data. ' + $fsInfoText.Trim())
                    }

                    $filesystemReady = $false
                    for ($attempt = 0; $attempt -lt 20; $attempt++) {
                        $fsInfoOutput = & "$env:SystemRoot\\System32\\fsutil.exe" fsinfo volumeinfo $driveRoot 2>&1
                        $fsInfoExitCode = $LASTEXITCODE
                        $fsInfoText = ($fsInfoOutput | Out-String)
                        if ($fsInfoExitCode -eq 0 -and $fsInfoText -match '(?im)File System Name\\s*:\\s*exFAT') {
                            $filesystemReady = $true
                            break
                        }
                        Start-Sleep -Milliseconds 500
                    }
                    if (-not $filesystemReady) {
                        throw ('Windows did not expose the formatted exFAT Android 17 volume at ' + $driveRoot + '. ' + $fsInfoText.Trim())
                    }

                    $persistDirectory = Join-Path $volumeRoot 'LineageOS'
                    New-Item -ItemType Directory -Path $persistDirectory -Force | Out-Null
                    $userdataPath = Join-Path $persistDirectory 'userdata.img'
                    $availableDataBytes = [long]$disk.Size - 1073741824
                    $targetDataBytes = [Math]::Min($RequestedDataBytes, $availableDataBytes)
                    if (-not (Test-Path -LiteralPath $userdataPath)) {
                        $pcx = [System.IO.File]::ReadAllBytes($PcxPath)
                        if ($pcx.Length -lt 16 -or [System.Text.Encoding]::ASCII.GetString($pcx,0,4) -ne 'PCX1') {
                            throw 'The Android 17 persistent-data template is invalid.'
                        }
                        $templateSize = [BitConverter]::ToUInt64($pcx,4)
                        if ($targetDataBytes -lt [long]$templateSize) { throw 'The selected VHDX does not have enough room for Android persistent data.' }
                        $stream = [System.IO.File]::Open($userdataPath,[System.IO.FileMode]::CreateNew,[System.IO.FileAccess]::ReadWrite,[System.IO.FileShare]::None)
                        try {
                            $stream.SetLength($targetDataBytes)
                            $cursor = 12
                            while ($cursor + 12 -le $pcx.Length) {
                                $position = [BitConverter]::ToUInt64($pcx,$cursor); $cursor += 8
                                $length = [BitConverter]::ToUInt32($pcx,$cursor); $cursor += 4
                                if ($length -eq 0) { break }
                                if ($length -gt 1048576 -or $position + $length -gt $templateSize -or $cursor + $length -gt $pcx.Length) {
                                    throw 'The Android 17 persistent-data template has an invalid record.'
                                }
                                $stream.Position = [long]$position
                                $stream.Write($pcx,$cursor,[int]$length)
                                $cursor += [int]$length
                            }
                            $stream.Flush($true)
                        } finally { $stream.Dispose() }
                    } else {
                        $existingLength = (Get-Item -LiteralPath $userdataPath).Length
                        if ($targetDataBytes -gt $existingLength) {
                            $stream = [System.IO.File]::Open($userdataPath,[System.IO.FileMode]::Open,[System.IO.FileAccess]::ReadWrite,[System.IO.FileShare]::None)
                            try { $stream.SetLength($targetDataBytes); $stream.Flush($true) } finally { $stream.Dispose() }
                        }
                    }
                    [System.IO.File]::WriteAllText($LogPath, 'Android 17 ISO and persistent userdata are ready on ' + $volumeRoot)
                } catch {
                    [System.IO.File]::WriteAllText($LogPath, 'ERROR: ' + $_.Exception.Message)
                    if ($mountedByUs) { Dismount-DiskImage -ImagePath $ImagePath -ErrorAction SilentlyContinue }
                    exit 1
                }
                if ($mountedByUs) {
                    Dismount-DiskImage -ImagePath $ImagePath -ErrorAction Stop | Out-Null
                    $detached = $false
                    for ($attempt = 0; $attempt -lt 20; $attempt++) {
                        $checkImage = Get-DiskImage -ImagePath $ImagePath -ErrorAction SilentlyContinue
                        if (-not $checkImage -or -not $checkImage.Attached) {
                            $detached = $true
                            break
                        }
                        Start-Sleep -Milliseconds 500
                    }
                    if (-not $detached) { throw ('Windows did not release the prepared VHDX: ' + $ImagePath) }
                }
                exit 0
                """.formatted(psLiteral(vhdx.toString()), psLiteral(iso.toString()), psLiteral(pcx.toString()),
                psLiteral(logPath.toString()), requestedDataBytes, selectedDiskSizeMb());
        Files.writeString(scriptPath, script, java.nio.charset.StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        Files.deleteIfExists(logPath);

        // Use -EncodedCommand for the elevated child so paths containing spaces,
        // apostrophes or non-ASCII characters cannot be split by Start-Process.
        String childScript = "& " + psLiteral(scriptPath.toString());
        String encodedChildScript = java.util.Base64.getEncoder().encodeToString(
                childScript.getBytes(java.nio.charset.StandardCharsets.UTF_16LE));
        String childArgs = "-NoProfile -ExecutionPolicy Bypass -EncodedCommand " + encodedChildScript;
        String command = "$ErrorActionPreference = 'Stop'; try { "
                + "$child = Start-Process -FilePath 'powershell.exe' -Verb RunAs -Wait -PassThru "
                + "-WindowStyle Hidden -ArgumentList " + psLiteral(childArgs)
                + " -ErrorAction Stop; if ($null -eq $child) { exit 1 }; exit $child.ExitCode "
                + "} catch { [Console]::Error.WriteLine($_.Exception.Message); exit 1 }";
        appendLog("Windows will ask permission to prepare the Android 17 VHDX storage drive.");
        try {
            runCommand(List.of("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", command),
                    Duration.ofMinutes(20), this::appendLog);
        } catch (Exception exception) {
            String scriptDetail = Files.isRegularFile(logPath) ? Files.readString(logPath).trim() : "";
            if (!scriptDetail.isBlank()) appendLog(scriptDetail);
            String detail = scriptDetail.isBlank() ? safeMessage(exception)
                    : scriptDetail + " (" + safeMessage(exception) + ")";
            throw new IOException("Could not prepare Android 17 storage. " + detail
                    + " Approve the Windows permission prompt if one appears.", exception);
        }
        if (Files.isRegularFile(logPath)) appendLog(Files.readString(logPath));
    }

    private void runTask(String title, Task task) {
        setBusy(true, title);
        appendLog(title);
        new SwingWorker<String, String>() {
            @Override
            protected String doInBackground() throws Exception {
                return task.run();
            }

            @Override
            protected void done() {
                try {
                    String result = get();
                    status.setText(result);
                    appendLog(result);
                } catch (Exception exception) {
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    status.setText("Setup stopped: " + safeMessage(cause));
                    appendLog("ERROR: " + safeMessage(cause));
                    showError(safeMessage(cause));
                } finally {
                    setBusy(false, "Ready");
                    refreshQemuStatus();
                    refreshFreeSpace();
                }
            }
        }.execute();
    }

    private void setBusy(boolean busy, String message) {
        for (JButton button : actionButtons) button.setEnabled(!busy);
        progress.setVisible(busy);
        progress.setIndeterminate(busy);
        if (!busy) {
            progress.setIndeterminate(false);
            progress.setValue(0);
        }
        if (message != null && !message.isBlank()) status.setText(message);
    }

    private void refreshQemuStatus() {
        Path qemu = findQemu();
        Path qemuImg = qemu == null ? null : findQemuImg(qemu);
        if (qemu != null && qemuImg != null) {
            qemuStatus.setText("Detected: " + qemu + "  ·  qemu-img ready");
            qemuStatus.setForeground(new java.awt.Color(117, 218, 178));
        } else {
            qemuStatus.setText("Not detected — install QEMU, including qemu-img.");
            qemuStatus.setForeground(new java.awt.Color(239, 183, 118));
        }
    }

    private void refreshFreeSpace() {
        try {
            Path folder = Path.of(folderField.getText().trim());
            Path existing = folder;
            while (existing != null && !Files.exists(existing)) existing = existing.getParent();
            if (existing == null) throw new IOException("No existing parent folder.");
            long free = Files.getFileStore(existing).getUsableSpace();
            freeSpaceStatus.setText("Free on selected drive: " + formatBytes(free)
                    + (free >= RECOMMENDED_FREE_BYTES ? "  ·  enough for the recommended setup" : "  ·  consider freeing more space"));
            freeSpaceStatus.setForeground(free >= RECOMMENDED_FREE_BYTES
                    ? new java.awt.Color(117, 218, 178) : new java.awt.Color(239, 183, 118));
        } catch (Exception exception) {
            freeSpaceStatus.setText("Free space could not be checked yet.");
        }
    }

    private void updateDiskStatus() {
        diskStatus.setText(selectedDiskSize() + " virtual maximum · dynamically expanding VHDX (uses real storage as it grows)");
    }

    private String selectedDiskSize() {
        return switch (diskSize.getSelectedIndex()) {
            case 0 -> "32G";
            case 2 -> "128G";
            case 3 -> "256G";
            default -> "64G";
        };
    }

    private int selectedDiskSizeMb() {
        return switch (diskSize.getSelectedIndex()) {
            case 0 -> 32 * 1024;
            case 2 -> 128 * 1024;
            case 3 -> 256 * 1024;
            default -> 64 * 1024;
        };
    }

    private Path defaultDataFolder() {
        return Path.of(System.getProperty("user.home", "."), ".pocketdroid");
    }


    private Path installQemuAutomatically() throws Exception {
        Path winget = findWinget();
        if (winget != null) {
            appendLog("Trying QEMU installation through winget at " + winget + "…");
            try {
                runCommand(List.of(winget.toString(), "install", "-e", "--id", WINGET_QEMU_ID, "--silent",
                        "--accept-package-agreements", "--accept-source-agreements"),
                        Duration.ofMinutes(15), this::appendLog);
                Path installed = findQemu();
                if (installed != null && findQemuImg(installed) != null) return installed;
                appendLog("winget finished, but QEMU tools were not detected. Switching to the verified installer…");
            } catch (Exception exception) {
                appendLog("winget was unavailable or failed: " + safeMessage(exception));
                appendLog("Switching to the verified official QEMU installer…");
            }
        } else {
            appendLog("winget is not installed. App Installer is not required; using the official QEMU installer instead.");
        }

        Path installer = defaultDataFolder().resolve("downloads").resolve("qemu-w64-setup-20261218.exe");
        if (!hasValidQemuInstaller(installer)) {
            Files.deleteIfExists(installer);
            downloadQemuInstaller(installer);
        } else {
            appendLog("A previously downloaded QEMU installer passed its SHA-512 check.");
        }

        appendLog("Launching the verified QEMU installer silently…");
        runCommand(List.of(installer.toString(), "/S"), Duration.ofMinutes(15), this::appendLog);

        Path installed = findQemu();
        for (int attempt = 0; installed == null && attempt < 15; attempt++) {
            Thread.sleep(1000);
            installed = findQemu();
        }
        if (installed == null) {
            throw new IOException("The QEMU installer finished, but qemu-system-x86_64.exe was not found. Restart Setup and use Detect QEMU.");
        }
        if (findQemuImg(installed) == null) {
            throw new IOException("QEMU was found at " + installed + " but qemu-img.exe is missing. Reinstall QEMU with its tools included.");
        }
        return installed;
    }

    private void downloadQemuInstaller(Path destination) throws Exception {
        Files.createDirectories(destination.getParent());
        long free = Files.getFileStore(destination.getParent()).getUsableSpace();
        if (free < 350L * 1024L * 1024L) {
            throw new IOException("At least 350 MB of free space is needed to download the QEMU installer.");
        }

        Path partial = destination.resolveSibling(destination.getFileName() + ".part");
        Files.deleteIfExists(partial);
        HttpURLConnection connection = (HttpURLConnection) URI.create(QEMU_INSTALLER_URL).toURL().openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(60000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "PocketDroid-Setup/" + VERSION);
        try {
            int response = connection.getResponseCode();
            if (response < 200 || response >= 300) {
                throw new IOException("QEMU download server returned HTTP " + response);
            }
            if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) {
                throw new IOException("QEMU installer download redirected away from HTTPS.");
            }
            long total = connection.getContentLengthLong();
            if (total > 0 && total < MIN_QEMU_INSTALLER_BYTES) {
                throw new IOException("The QEMU download response is too small to be the Windows installer.");
            }

            long downloaded = 0;
            try (InputStream input = connection.getInputStream();
                 var output = Files.newOutputStream(partial, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[1024 * 1024];
                int count;
                long lastUpdate = 0;
                while ((count = input.read(buffer)) >= 0) {
                    if (count == 0) continue;
                    output.write(buffer, 0, count);
                    downloaded += count;
                    if (System.nanoTime() - lastUpdate > 250_000_000L) {
                        long current = downloaded;
                        long length = total;
                        SwingUtilities.invokeLater(() -> {
                            if (length > 0) {
                                progress.setIndeterminate(false);
                                progress.setValue((int) Math.min(100, current * 100 / length));
                            } else {
                                progress.setIndeterminate(true);
                            }
                            status.setText("Downloading QEMU: " + formatBytes(current)
                                    + (length > 0 ? " / " + formatBytes(length) : ""));
                        });
                        lastUpdate = System.nanoTime();
                    }
                }
            }
            if (downloaded < MIN_QEMU_INSTALLER_BYTES) {
                throw new IOException("The downloaded QEMU installer is incomplete ("
                        + formatBytes(downloaded) + ").");
            }
            if (!hasValidQemuInstaller(partial)) {
                throw new IOException("The QEMU installer failed its SHA-512 integrity check. The file will not be run.");
            }
            Files.move(partial, destination, StandardCopyOption.REPLACE_EXISTING);
            appendLog("Downloaded and verified QEMU Windows installer (" + formatBytes(downloaded) + ").");
        } finally {
            connection.disconnect();
            Files.deleteIfExists(partial);
        }
    }

    private static boolean hasValidQemuInstaller(Path installer) throws Exception {
        if (!Files.isRegularFile(installer) || Files.size(installer) < MIN_QEMU_INSTALLER_BYTES) return false;
        MessageDigest digest = MessageDigest.getInstance("SHA-512");
        try (InputStream input = Files.newInputStream(installer)) {
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) {
                if (count > 0) digest.update(buffer, 0, count);
            }
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        return QEMU_INSTALLER_SHA512.equalsIgnoreCase(actual);
    }

    private static Path findQemu() {
        String configured = System.getenv("POCKETDROID_QEMU");
        if (configured != null && !configured.isBlank()) {
            Path path = Path.of(configured);
            if (Files.isRegularFile(path)) return path;
        }
        String programFiles = System.getenv("ProgramFiles");
        List<Path> candidates = new ArrayList<>();
        candidates.add(Path.of("C:/Program Files/qemu/qemu-system-x86_64.exe"));
        candidates.add(Path.of("C:/Program Files/QEMU/qemu-system-x86_64.exe"));
        if (programFiles != null) candidates.add(Path.of(programFiles, "qemu", "qemu-system-x86_64.exe"));
        candidates.add(Path.of(System.getProperty("user.home", "."), "scoop/apps/qemu/current/qemu-system-x86_64.exe"));
        candidates.add(Path.of(System.getProperty("user.home", "."), "AppData/Local/Programs/QEMU/qemu-system-x86_64.exe"));
        for (Path candidate : candidates) if (Files.isRegularFile(candidate)) return candidate;
        return findOnPath("qemu-system-x86_64.exe");
    }

    private static Path findWinget() {
        Path candidate = findOnPath("winget.exe");
        if (candidate == null) candidate = findOnPath("winget");
        if (candidate != null) return candidate;

        List<Path> candidates = new ArrayList<>();
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) {
            candidates.add(Path.of(localAppData, "Microsoft", "WindowsApps", "winget.exe"));
        }
        candidates.add(Path.of(System.getProperty("user.home", "."), "AppData", "Local",
                "Microsoft", "WindowsApps", "winget.exe"));
        for (Path path : candidates) {
            if (Files.isRegularFile(path)) return path;
        }
        return null;
    }

    private static Path findQemuImg(Path qemu) {
        Path sibling = qemu.resolveSibling("qemu-img.exe");
        if (Files.isRegularFile(sibling)) return sibling;
        return findOnPath("qemu-img.exe");
    }

    private static Path findOnPath(String executable) {
        String pathValue = System.getenv("PATH");
        if (pathValue != null) {
            for (String entry : pathValue.split(java.io.File.pathSeparator)) {
                if (entry == null || entry.isBlank()) continue;
                Path candidate = Path.of(entry).resolve(executable);
                if (Files.isRegularFile(candidate)) return candidate;
            }
        }
        return null;
    }

    private static void runCommand(List<String> command, Duration timeout, Consumer<String> output) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        Thread reader = new Thread(() -> {
            try (BufferedReader input = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = input.readLine()) != null) output.accept(line);
            } catch (IOException ignored) {
                // The process exit code is the authoritative result.
            }
        }, "PocketDroid-Setup-Command-Output");
        reader.setDaemon(true);
        reader.start();
        if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            throw new IOException("Command timed out: " + command.get(0));
        }
        reader.join(2000);
        if (process.exitValue() != 0) {
            throw new IOException("Command failed (" + process.exitValue() + "): " + String.join(" ", command));
        }
    }

    private void appendLog(String line) {
        SwingUtilities.invokeLater(() -> {
            log.append(line + System.lineSeparator());
            log.setCaretPosition(log.getDocument().getLength());
        });
    }

    private void openPath(Path path) {
        try {
            Files.createDirectories(path);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(path.toFile());
        } catch (Exception exception) {
            showError(safeMessage(exception));
        }
    }

    private void openUrl(String url) {
        try {
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception exception) {
            showError(safeMessage(exception));
        }
    }

    private void showInfo(String message) {
        JOptionPane.showMessageDialog(frame, message, "PocketDroid Setup", JOptionPane.INFORMATION_MESSAGE);
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(frame, message, "PocketDroid Setup", JOptionPane.ERROR_MESSAGE);
    }

    private static String safeMessage(Throwable exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    private static String formatBytes(long bytes) {
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 1) return String.format(Locale.ROOT, "%.1f GB", gb);
        return String.format(Locale.ROOT, "%.0f MB", bytes / (1024.0 * 1024.0));
    }

    @FunctionalInterface
    private interface Task {
        String run() throws Exception;
    }
}
