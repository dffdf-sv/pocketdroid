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
    private static final String VERSION = "1.3.3";
    private static final String WINGET_QEMU_ID = "SoftwareFreedomConservancy.QEMU";
    private static final String QEMU_INSTALLER_URL =
            "https://qemu.weilnetz.de/w64/qemu-w64-setup-20261218.exe";
    // SHA-512 published alongside the official Windows installer.
    private static final String QEMU_INSTALLER_SHA512 =
            "ce9e978ccf715a9cb987c7097ce7e99eb60567af771672eb215895943e89e3e0fa86dafa21394cd4dcfcb9b3f796515c43daa3dd1bef8983917bcc0466a6d2c8";
    private static final long MIN_QEMU_INSTALLER_BYTES = 100L * 1024L * 1024L;
    private static final String ANDROID_X86_URL = "https://sourceforge.net/projects/android-x86/files/";
    private static final String BLISS_URL = "https://blissos.org/download.html";
    private static final long MIN_ISO_BYTES = 100L * 1024L * 1024L;
    private static final long RECOMMENDED_FREE_BYTES = 20L * 1024L * 1024L * 1024L;

    private final JFrame frame = new JFrame("PocketDroid Setup");
    private final JTextField isoField = new JTextField(42);
    private final JTextField urlField = new JTextField(42);
    private final JTextField folderField = new JTextField(42);
    private final JComboBox<String> diskSize = new JComboBox<>(new String[]{
            "32 GB — basic Android",
            "64 GB — recommended",
            "128 GB — lots of apps and files",
            "256 GB — large app/media library"
    });
    private final JLabel qemuStatus = new JLabel("Checking QEMU…");
    private final JLabel diskStatus = new JLabel("64 GB virtual maximum · sparse disk");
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
        JPanel isoPanel = section("2  ·  Android installer image");
        isoField.setEditable(false);
        styleField(isoField);
        isoPanel.add(isoField, BorderLayout.CENTER);
        JButton browseIso = button("Browse for ISO…");
        browseIso.addActionListener(e -> chooseIso());
        addButton(browseIso);
        isoPanel.add(browseIso, BorderLayout.EAST);

        JPanel isoBottom = new JPanel(new BorderLayout(8, 6));
        isoBottom.setOpaque(false);
        styleField(urlField);
        urlField.setText("");
        urlField.setToolTipText("Paste a direct HTTPS link to an .iso file");
        urlField.putClientProperty("JTextField.placeholderText", "Paste a direct HTTPS .iso download link");
        JButton downloadIso = button("Download ISO");
        downloadIso.addActionListener(e -> downloadIso());
        addButton(downloadIso);
        isoBottom.add(urlField, BorderLayout.CENTER);
        isoBottom.add(downloadIso, BorderLayout.EAST);
        JPanel isoLinks = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        isoLinks.setOpaque(false);
        isoLinks.add(linkButton("Android-x86 downloads", ANDROID_X86_URL));
        isoLinks.add(linkButton("Bliss OS download notes", BLISS_URL));
        JPanel isoSouth = new JPanel(new BorderLayout(4, 5));
        isoSouth.setOpaque(false);
        isoSouth.add(isoBottom, BorderLayout.NORTH);
        isoSouth.add(isoLinks, BorderLayout.SOUTH);
        isoPanel.add(isoSouth, BorderLayout.SOUTH);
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
        JLabel sizeLabel = label("Expandable virtual-disk limit:");
        sizeRow.add(sizeLabel);
        diskSize.setSelectedIndex(1);
        diskSize.setFocusable(false);
        diskSize.addActionListener(e -> updateDiskStatus());
        sizeRow.add(diskSize);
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
        JLabel noteText = label("Keep about 20 GB free for setup and first use. The qcow2 file grows only as Android writes data; it does not reserve the full limit now.");
        noteText.setForeground(new java.awt.Color(166, 181, 205));
        storageNotes.add(noteText, note);
        storagePanel.add(storageNotes, BorderLayout.SOUTH);
        content.add(storagePanel, gbc);

        gbc.gridy++;
        JPanel preparePanel = section("4  ·  Prepare PocketDroid");
        JLabel prepareText = label("Checks QEMU and the ISO, creates the persistent data disk if needed, and writes pocketdroid.properties.");
        preparePanel.add(prepareText, BorderLayout.NORTH);
        JButton prepare = button("Prepare Android VM");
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
        JLabel afterText = label("After preparation: launch Minecraft → right-click the PocketDroid phone → Install Android from ISO.");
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
        appendLog("VM RAM: 1,024 MB. Default disk limit: 64 GB. Data stays outside Minecraft saves.");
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

    private void chooseIso() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Choose a bootable Android x86_64 ISO");
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("ISO disk image (*.iso)", "iso"));
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            isoField.setText(chooser.getSelectedFile().toPath().toAbsolutePath().toString());
            appendLog("Selected Android ISO: " + isoField.getText());
        }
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

    private void downloadIso() {
        String address = urlField.getText().trim();
        if (address.isBlank()) {
            showError("Paste a direct HTTPS link to an .iso file first.");
            return;
        }
        runTask("Downloading Android ISO…", () -> {
            URI uri = URI.create(address);
            if (!"https".equalsIgnoreCase(uri.getScheme())) throw new IOException("For safety, ISO downloads must use HTTPS.");
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
            if (!path.contains(".iso")) throw new IOException("The link must point directly to a file ending in .iso (SourceForge links may end in /download), not a ZIP or web page.");
            Path destination = defaultDataFolder().resolve("android-x86.iso");
            Files.createDirectories(destination.getParent());
            HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "PocketDroid-Setup/" + VERSION);
            int response = connection.getResponseCode();
            if (response < 200 || response >= 300) throw new IOException("Download server returned HTTP " + response);
            long total = connection.getContentLengthLong();
            long downloaded = 0;
            try (InputStream input = connection.getInputStream();
                 var output = Files.newOutputStream(destination, StandardOpenOption.CREATE,
                         StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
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
                                int value = (int) Math.min(100, current * 100 / length);
                                progress.setIndeterminate(false);
                                progress.setValue(value);
                            } else {
                                progress.setIndeterminate(true);
                            }
                            status.setText("Downloaded " + formatBytes(current)
                                    + (length > 0 ? " of " + formatBytes(length) : ""));
                        });
                        lastUpdate = System.nanoTime();
                    }
                }
            } finally {
                connection.disconnect();
            }
            if (downloaded < MIN_ISO_BYTES) {
                Files.deleteIfExists(destination);
                throw new IOException("Downloaded file is too small to be a normal Android installer ISO. It was removed.");
            }
            SwingUtilities.invokeLater(() -> isoField.setText(destination.toString()));
            return "Downloaded Android ISO (" + formatBytes(downloaded) + ") to " + destination;
        });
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
        runTask("Preparing the Android VM…", () -> {
            Path qemu = findQemu();
            if (qemu == null || findQemuImg(qemu) == null) {
                qemu = installQemuAutomatically();
            }
            Path qemuImg = findQemuImg(qemu);
            if (qemuImg == null) throw new IOException("qemu-img was not found beside QEMU.");
            String rawIso = isoField.getText().trim();
            if (rawIso.isBlank()) throw new IOException("Choose or download a bootable Android x86_64 ISO first.");
            Path iso = Path.of(rawIso).toAbsolutePath().normalize();
            if (!Files.isRegularFile(iso) || !iso.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".iso")) {
                throw new IOException("The selected Android ISO file does not exist or is not an .iso.");
            }
            long isoBytes = Files.size(iso);
            if (isoBytes < MIN_ISO_BYTES) throw new IOException("The selected file is too small to be a valid Android installer ISO.");

            Path dataFolder = Path.of(folderField.getText().trim()).toAbsolutePath().normalize();
            Files.createDirectories(dataFolder);
            FileStore store = Files.getFileStore(dataFolder);
            long free = store.getUsableSpace();
            if (free < 8L * 1024L * 1024L * 1024L) {
                throw new IOException("Less than 8 GB is free on the selected drive. Free some space before installing Android.");
            }

            Path disk = dataFolder.resolve("android-data.qcow2");
            String virtualSize = selectedDiskSize();
            if (Files.exists(disk)) {
                appendLog("Existing Android data disk found. It will not be replaced or resized.");
            } else {
                appendLog("Creating sparse virtual disk with maximum capacity " + virtualSize + "…");
                runCommand(List.of(qemuImg.toString(), "create", "-f", "qcow2", disk.toString(), virtualSize),
                        Duration.ofMinutes(2), this::appendLog);
            }

            Properties config = new Properties();
            config.setProperty("qemuPath", qemu.toString());
            config.setProperty("isoPath", iso.toString());
            config.setProperty("diskPath", disk.toString());
            config.setProperty("diskSize", virtualSize);
            config.setProperty("memoryMb", "1024");
            config.setProperty("dataFolder", dataFolder.toString());

            Path propertiesFile = defaultDataFolder().resolve("pocketdroid.properties");
            Files.createDirectories(propertiesFile.getParent());
            try (BufferedWriter writer = Files.newBufferedWriter(propertiesFile, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                config.store(writer, "PocketDroid Setup " + VERSION + " — Android VM configuration");
            }

            return "PocketDroid is prepared. Config: " + propertiesFile
                    + " | Android ISO: " + isoBytes / (1024L * 1024L) + " MB"
                    + " | free host space: " + formatBytes(free)
                    + " | sparse virtual disk: " + virtualSize;
        });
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
        diskStatus.setText(selectedDiskSize() + " virtual maximum · sparse disk (uses real storage as it grows)");
    }

    private String selectedDiskSize() {
        return switch (diskSize.getSelectedIndex()) {
            case 0 -> "32G";
            case 2 -> "128G";
            case 3 -> "256G";
            default -> "64G";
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
