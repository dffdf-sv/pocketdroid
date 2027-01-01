package dev.pocketdroid.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.lwjgl.glfw.GLFW;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** A phone-shaped Android launcher and app shell rendered inside Minecraft. */
public final class PhoneScreen extends Screen {
    public enum Page { MIRROR, HOME, CLOCK, MAPS, CALCULATOR, CONTACTS, SETTINGS, ANDROID, DISCORD, FACETIME }

    private static final int BASE_WIDTH = 340;
    private static final int BASE_HEIGHT = 640;
    private static final int WHITE = 0xFFF7F8FC;
    private static final int MUTED = 0xFFB8C0D5;
    private static final int DARK = 0xFF11131B;
    private static final int PANEL = 0xFF202432;
    private static final int PURPLE = 0xFF5865F2;
    private static final int GREEN = 0xFF21C58E;
    private static final int LANDSCAPE_WIDTH = 640;
    private static final int LANDSCAPE_HEIGHT = 340;

    private static boolean landscapeMirrorMode;

    private final Page page;
    private String statusMessage = "";
    private String faceTimeLink = "";
    private String calculatorInput = "";
    private String calculatorResult = "";
    private boolean faceTimeInputFocused;
    private int mirrorButtonMask;
    private float uiScale = 1.0F;
    private int phoneLeft;
    private int phoneTop;
    private int mirrorRenderLeft = 14;
    private int mirrorRenderTop = 30;
    private int mirrorRenderWidth = 312;
    private int mirrorRenderHeight = 580;
    private int landscapeRenderLeft = 30;
    private int landscapeRenderTop = 10;
    private int landscapeRenderWidth = 600;
    private int landscapeRenderHeight = 320;

    public PhoneScreen() {
        this(Page.MIRROR);
    }

    public PhoneScreen(Page page) {
        super(Component.literal("PocketDroid"));
        this.page = page;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        // Fit the handset in its current orientation. The phone never upscales
        // beyond its native design size and keeps its aspect ratio in either mode.
        boolean landscape = page == Page.MIRROR && landscapeMirrorMode;
        float footprintWidth = landscape ? 650.0F : 355.0F;
        float footprintHeight = landscape ? 355.0F : 640.0F;
        float availableWidth = Math.max(1.0F, this.width - 32.0F - 66.0F);
        float availableHeight = Math.max(1.0F, this.height - 32.0F);
        uiScale = Math.min(1.0F, Math.min(availableWidth / footprintWidth, availableHeight / footprintHeight));
        uiScale = Math.max(0.05F, uiScale);
        phoneLeft = Math.round(8.0F + (availableWidth - footprintWidth * uiScale) / 2.0F + 5.0F * uiScale);
        phoneTop = Math.round((this.height - footprintHeight * uiScale) / 2.0F);
    }

    private void go(Page target) {
        Minecraft.getInstance().setScreen(new PhoneScreen(target));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, 0xB9000000);
        graphics.pose().pushMatrix();
        graphics.pose().translate((float) phoneLeft, (float) phoneTop);
        graphics.pose().scale(uiScale, uiScale);

        if (page == Page.MIRROR && landscapeMirrorMode) {
            renderLandscapePhone(graphics);
            graphics.pose().popMatrix();
            renderOrientationControl(graphics);
            super.render(graphics, mouseX, mouseY, partialTick);
            return;
        }

        // Polished aluminium frame, black glass bezel, camera island and side buttons.
        roundRect(graphics, -5, 4, 350, 632, 46, 0xFF050609);
        roundRect(graphics, 0, 0, BASE_WIDTH, BASE_HEIGHT, 43, 0xFF929AA8);
        roundRect(graphics, 3, 3, 334, 634, 40, 0xFF151923);
        roundRect(graphics, 8, 8, 324, 624, 35, DARK);
        roundRect(graphics, 335, 132, 4, 54, 2, 0xFF737D8B);
        roundRect(graphics, 335, 198, 4, 34, 2, 0xFF737D8B);
        roundRect(graphics, 143, 9, 54, 17, 9, 0xFF050609);
        circle(graphics, 188, 17, 4, 0xFF182C42);
        circle(graphics, 188, 17, 2, 0xFF315C79);

        if (page == Page.MIRROR) {
            graphics.fill(10, 10, 330, 630, DARK);
            renderMirror(graphics);
            // Front camera island sits above the mirrored Android pixels.
            roundRect(graphics, 143, 9, 54, 17, 9, 0xFF050609);
            circle(graphics, 188, 17, 4, 0xFF182C42);
            circle(graphics, 188, 17, 2, 0xFF315C79);
        } else if (page == Page.HOME) {
            drawWallpaper(graphics);
            drawStatusBar(graphics, true);
            renderHome(graphics);
        } else {
            graphics.fill(10, 10, 330, 630, DARK);
            drawStatusBar(graphics, false);
            renderApp(graphics);
        }
        if (page != Page.MIRROR) drawGestureBar(graphics);
        graphics.pose().popMatrix();
        if (page == Page.MIRROR) renderOrientationControl(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderOrientationControl(GuiGraphics g) {
        int x = Math.max(4, this.width - 64);
        int y = 16;
        roundRect(g, x, y, 54, 34, 10, 0xFF252D40);
        g.drawCenteredString(this.font, "ROTATE", x + 27, y + 12, WHITE);
    }

    private boolean isOrientationControl(double mouseX, double mouseY) {
        int x = Math.max(4, this.width - 64);
        int y = 16;
        return mouseX >= x && mouseX < x + 54 && mouseY >= y && mouseY < y + 34;
    }

    private void toggleOrientation() {
        landscapeMirrorMode = !landscapeMirrorMode;
        PocketDroidEngine.rotateDisplayTo(landscapeMirrorMode);
        init();
    }

    private void renderLandscapePhone(GuiGraphics g) {
        // Horizontal handset shell. Its Android framebuffer is rendered directly
        // in landscape coordinates, so text and touch targets stay upright.
        roundRect(g, -5, 4, 650, 332, 46, 0xFF050609);
        roundRect(g, 0, 0, LANDSCAPE_WIDTH, LANDSCAPE_HEIGHT, 43, 0xFF929AA8);
        roundRect(g, 3, 3, 634, 334, 40, 0xFF151923);
        roundRect(g, 8, 8, 624, 324, 35, DARK);
        roundRect(g, 2, 140, 5, 58, 2, 0xFF737D8B);
        roundRect(g, 633, 132, 4, 54, 2, 0xFF737D8B);
        roundRect(g, 633, 198, 4, 34, 2, 0xFF737D8B);
        roundRect(g, 8, 143, 16, 54, 8, 0xFF050609);
        circle(g, 16, 170, 4, 0xFF182C42);
        circle(g, 16, 170, 2, 0xFF315C79);

        g.fill(30, 10, 630, 330, 0xFF000000);
        renderLandscapeMirror(g);
    }

    private void renderLandscapeMirror(GuiGraphics g) {
        PocketDroidEngine.Frame frame = PocketDroidEngine.latestFrame();
        Identifier texture = PocketDroidEngine.updateTexture();
        if (frame != null && texture != null) {
            updateLandscapeMirrorBounds(frame);
            g.fill(landscapeRenderLeft, landscapeRenderTop,
                    landscapeRenderLeft + landscapeRenderWidth, landscapeRenderTop + landscapeRenderHeight, 0xFF000000);
            g.blit(RenderPipelines.GUI_TEXTURED, texture, landscapeRenderLeft, landscapeRenderTop, 0.0F, 0.0F,
                    landscapeRenderWidth, landscapeRenderHeight, frame.width(), frame.height());
            return;
        }

        g.drawCenteredString(this.font, "POCKETDROID ANDROID", 330, 106, WHITE);
        g.drawCenteredString(this.font, "Landscape mode · use the ROTATE button to return", 330, 130, MUTED);
        g.drawCenteredString(this.font, PocketDroidEngine.getStatus(), 330, 156, GREEN);
        drawButton(g, 160, 190, 340, 44, "Start Android / reconnect", 0xFF276E5C);
    }

    private void drawWallpaper(GuiGraphics g) {
        g.fill(10, 10, 330, 630, 0xFF20294B);
        for (int i = 0; i < 155; i++) {
            int shade = Math.max(0, 34 - i / 5);
            int color = 0xFF000000 | ((25 + shade) << 16) | ((38 + shade) << 8) | Math.min(255, 90 + shade * 3);
            g.fill(10, 10 + i * 4, 330, 14 + i * 4, color);
        }
        circle(g, 270, 195, 52, 0x443D76C8);
        circle(g, 82, 405, 75, 0x333F5BC1);
        circle(g, 255, 485, 62, 0x225F4AC8);
        roundRect(g, 18, 48, 304, 2, 1, 0x22FFFFFF);
    }

    private void drawStatusBar(GuiGraphics g, boolean light) {
        int color = light ? WHITE : 0xFFE7EAF1;
        String time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));
        g.drawString(this.font, time, 25, 24, color, false);
        // Tiny Wi-Fi, mobile signal and battery glyphs.
        roundRect(g, 276, 25, 3, 5, 1, color);
        roundRect(g, 281, 22, 3, 8, 1, color);
        roundRect(g, 286, 19, 3, 11, 1, color);
        roundRect(g, 296, 21, 18, 10, 2, color);
        roundRect(g, 298, 23, 12, 6, 1, light ? 0xFF6CE0AC : GREEN);
        roundRect(g, 315, 24, 2, 4, 1, color);
        g.drawString(this.font, "5G", 257, 24, color, false);
    }

    private void renderHome(GuiGraphics g) {
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.UK));
        g.drawString(this.font, date, 27, 70, WHITE, false);
        drawLargeText(g, LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")), 25, 91, 3.2F, WHITE);

        roundRect(g, 22, 166, 296, 74, 20, 0x553B4771);
        g.drawString(this.font, "POCKETDROID", 38, 183, 0xFFDCE5FF, false);
        Player player = Minecraft.getInstance().player;
        String world = player == null ? "Ready when you are" : player.level().dimension().identifier().toString().toUpperCase(Locale.ROOT);
        g.drawString(this.font, trim(world, 28), 38, 202, WHITE, false);
        g.drawString(this.font, player == null ? "No world connected" : "X " + player.getBlockX() + "   Y " + player.getBlockY() + "   Z " + player.getBlockZ(),
                38, 220, MUTED, false);

        drawAppIcon(g, 26, 276, 50, 0xFF3D79D8, "C", "Clock");
        drawAppIcon(g, 101, 276, 50, 0xFF27A58B, "M", "Maps");
        drawAppIcon(g, 176, 276, 50, 0xFF687385, "÷", "Calculator");
        drawAppIcon(g, 251, 276, 50, 0xFF778397, "S", "Settings");
        drawAppIcon(g, 26, 372, 50, PURPLE, "D", "Discord");
        drawAppIcon(g, 101, 372, 50, 0xFF229E82, "F", "FaceTime");
        drawAppIcon(g, 176, 372, 50, 0xFF3D8DCC, "A", "Android");
        drawAppIcon(g, 251, 372, 50, 0xFFCE8054, "C", "Contacts");

        roundRect(g, 20, 510, 300, 70, 23, 0x553D4665);
        drawDockIcon(g, 42, 522, 42, 0xFF278C75, "P");
        drawDockIcon(g, 117, 522, 42, PURPLE, "D");
        drawDockIcon(g, 192, 522, 42, 0xFF229E82, "F");
        drawDockIcon(g, 267, 522, 42, 0xFF65728B, "•••");
        g.drawCenteredString(this.font, "PocketDroid", 170, 597, 0xDDEAF0FF);
    }

    private void renderMirror(GuiGraphics g) {
        PocketDroidEngine.Frame frame = PocketDroidEngine.latestFrame();
        Identifier texture = PocketDroidEngine.updateTexture();
        if (frame != null && texture != null) {
            // Preserve the guest's real aspect ratio. Letterbox rather than stretch
            // the Android framebuffer to fit the handset on unusual display sizes.
            updateMirrorBounds(frame);
            g.fill(14, 30, 326, 610, 0xFF000000);
            g.blit(RenderPipelines.GUI_TEXTURED, texture, mirrorRenderLeft, mirrorRenderTop, 0.0F, 0.0F,
                    mirrorRenderWidth, mirrorRenderHeight, frame.width(), frame.height());
            return;
        }
        mirrorRenderLeft = 14;
        mirrorRenderTop = 30;
        mirrorRenderWidth = 312;
        mirrorRenderHeight = 580;

        roundRect(g, 22, 102, 296, 150, 22, 0xFF202B3B);
        g.drawCenteredString(this.font, "POCKETDROID · ANDROID 17", 170, 127, WHITE);
        g.drawCenteredString(this.font, "LineageOS 24 for x86-64 PCs", 170, 151, 0xFFBFD5F4);
        g.drawCenteredString(this.font, (PocketDroidEngine.getGuestRamMb() / 1024) + " GB guest RAM", 170, 174, GREEN);
        g.drawCenteredString(this.font, "Persistent live Android session", 170, 198, MUTED);
        g.drawCenteredString(this.font, "Welcome tour opens on first boot.", 170, 216, MUTED);

        drawButton(g, 22, 284, 296, 48, "Boot Android 17", 0xFF347FC0);
        drawButton(g, 22, 344, 296, 48, "Reconnect to Android 17", 0xFF276E5C);
        drawButton(g, 22, 404, 296, 44, "Stop background Android", 0xFF773C4C);
        g.drawWordWrap(this.font, Component.literal(PocketDroidEngine.getStatus()), 30, 470, 280, MUTED);
        g.drawWordWrap(this.font, Component.literal("Setup: open PocketDroid Setup and choose Download Android 17 & Prepare. "
                + "It downloads the image, prepares persistent storage and configures direct boot."), 30, 526, 280, 0xFF8998B0);
    }


    private void updateMirrorBounds(PocketDroidEngine.Frame frame) {
        // Fit the complete guest framebuffer inside the portrait glass. Never crop
        // or distort Android when the guest changes resolution or orientation.
        float scale = Math.min(312.0F / Math.max(1, frame.width()), 580.0F / Math.max(1, frame.height()));
        mirrorRenderWidth = Math.max(1, Math.round(frame.width() * scale));
        mirrorRenderHeight = Math.max(1, Math.round(frame.height() * scale));
        mirrorRenderLeft = 14 + (312 - mirrorRenderWidth) / 2;
        mirrorRenderTop = 30 + (580 - mirrorRenderHeight) / 2;
    }

    private void updateLandscapeMirrorBounds(PocketDroidEngine.Frame frame) {
        // Same aspect-preserving fit for landscape; keep the entire desktop visible.
        float scale = Math.min(600.0F / Math.max(1, frame.width()), 320.0F / Math.max(1, frame.height()));
        landscapeRenderWidth = Math.max(1, Math.round(frame.width() * scale));
        landscapeRenderHeight = Math.max(1, Math.round(frame.height() * scale));
        landscapeRenderLeft = 30 + (600 - landscapeRenderWidth) / 2;
        landscapeRenderTop = 10 + (320 - landscapeRenderHeight) / 2;
    }

    private void renderApp(GuiGraphics g) {
        drawBackControl(g);
        switch (page) {
            case MIRROR -> renderMirror(g);
            case CLOCK -> renderClock(g);
            case MAPS -> renderMaps(g);
            case CALCULATOR -> renderCalculator(g);
            case CONTACTS -> renderContacts(g);
            case SETTINGS -> renderSettings(g);
            case ANDROID -> renderAndroid(g);
            case DISCORD -> renderDiscord(g);
            case FACETIME -> renderFaceTime(g);
            case HOME -> renderHome(g);
        }
    }

    private void drawBackControl(GuiGraphics g) {
        roundRect(g, 20, 53, 42, 34, 15, PANEL);
        g.drawCenteredString(this.font, "‹", 41, 64, WHITE);
        g.drawString(this.font, pageTitle(), 72, 65, WHITE, false);
        g.drawString(this.font, "POCKETDROID", 72, 80, MUTED, false);
        roundRect(g, 20, 101, 300, 1, 1, 0x443F4B60);
    }

    private String pageTitle() {
        return switch (page) {
            case CLOCK -> "Clock";
            case MAPS -> "Maps";
            case CALCULATOR -> "Calculator";
            case CONTACTS -> "Contacts";
            case SETTINGS -> "Settings";
            case ANDROID -> "Android OS";
            case DISCORD -> "Discord";
            case FACETIME -> "FaceTime";
            case MIRROR -> "Android Mirror";
            default -> "Home";
        };
    }

    private void renderClock(GuiGraphics g) {
        g.drawString(this.font, "LOCAL TIME", 28, 132, MUTED, false);
        drawLargeText(g, LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")), 28, 161, 2.15F, WHITE);
        g.drawString(this.font, LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.UK)), 28, 205, MUTED, false);
        Level level = Minecraft.getInstance().level;
        roundRect(g, 22, 248, 296, 82, 18, PANEL);
        g.drawString(this.font, "MINECRAFT WORLD", 38, 264, MUTED, false);
        if (level != null) {
            long ticks = Math.floorMod(level.getDayTime(), 24000L);
            long hours = ticks * 24L / 24000L;
            long minutes = ticks * 1440L / 24000L % 60L;
            g.drawString(this.font, String.format(Locale.ROOT, "%02d:%02d", hours, minutes), 38, 286, WHITE, false);
            g.drawString(this.font, "Day " + (level.getDayTime() / 24000L + 1), 230, 286, GREEN, false);
        } else {
            g.drawString(this.font, "Join a world to see its time", 38, 290, MUTED, false);
        }
    }

    private void renderMaps(GuiGraphics g) {
        Player player = Minecraft.getInstance().player;
        roundRect(g, 22, 124, 296, 230, 20, 0xFF1A2630);
        circle(g, 170, 230, 72, 0xFF243A44);
        circle(g, 170, 230, 53, 0xFF2A4A53);
        circle(g, 170, 230, 31, 0xFF315E62);
        g.fill(168, 158, 172, 300, 0x557DD5C6);
        g.fill(98, 228, 242, 232, 0x557DD5C6);
        circle(g, 170, 230, 9, 0xFF71E0C1);
        g.drawCenteredString(this.font, "N", 170, 141, WHITE);
        if (player == null) {
            g.drawString(this.font, "No active world", 29, 376, MUTED, false);
            return;
        }
        BlockPos pos = player.blockPosition();
        Direction facing = player.getDirection();
        roundRect(g, 22, 372, 296, 120, 18, PANEL);
        g.drawString(this.font, "CURRENT POSITION", 38, 389, MUTED, false);
        g.drawString(this.font, "X  " + pos.getX(), 38, 415, WHITE, false);
        g.drawString(this.font, "Y  " + pos.getY(), 126, 415, WHITE, false);
        g.drawString(this.font, "Z  " + pos.getZ(), 214, 415, WHITE, false);
        g.drawString(this.font, "Facing " + facing.getName().toUpperCase(Locale.ROOT), 38, 451, GREEN, false);
    }

    private void renderCalculator(GuiGraphics g) {
        roundRect(g, 22, 124, 296, 88, 18, PANEL);
        g.drawString(this.font, calculatorInput.isBlank() ? "Enter an expression" : calculatorInput, 38, 149, MUTED, false);
        g.drawString(this.font, calculatorResult.isBlank() ? "0" : calculatorResult, 38, 176, WHITE, false);
        String[][] keys = {{"7", "8", "9", "÷"}, {"4", "5", "6", "×"}, {"1", "2", "3", "−"}, {"C", "0", ".", "+"}};
        for (int row = 0; row < keys.length; row++) {
            for (int col = 0; col < keys[row].length; col++) {
                int x = 22 + col * 75;
                int y = 230 + row * 65;
                int color = col == 3 ? 0xFF35425D : PANEL;
                roundRect(g, x, y, 65, 54, 15, color);
                g.drawCenteredString(this.font, keys[row][col], x + 32, y + 20, WHITE);
            }
        }
        roundRect(g, 22, 500, 296, 48, 16, PURPLE);
        g.drawCenteredString(this.font, "=   Calculate", 170, 518, WHITE);
    }

    private void renderContacts(GuiGraphics g) {
        Player player = Minecraft.getInstance().player;
        roundRect(g, 22, 126, 296, 92, 18, PANEL);
        circle(g, 66, 172, 25, 0xFFCE8054);
        g.drawCenteredString(this.font, player == null ? "?" : player.getName().getString().substring(0, 1).toUpperCase(Locale.ROOT), 66, 166, WHITE);
        g.drawString(this.font, player == null ? "No player connected" : player.getName().getString(), 104, 157, WHITE, false);
        g.drawString(this.font, "Minecraft profile", 104, 177, MUTED, false);
        roundRect(g, 22, 238, 296, 52, 16, 0xFF2B3546);
        g.drawCenteredString(this.font, "Open Minecraft chat", 170, 257, WHITE);
        g.drawString(this.font, "Discord messages are handled by Discord", 27, 321, MUTED, false);
        g.drawString(this.font, "inside PocketDroid Android.", 27, 339, MUTED, false);
    }

    private void renderSettings(GuiGraphics g) {
        drawInfoRow(g, 126, "Device", "PocketDroid Android handset");
        drawInfoRow(g, 184, "Minecraft", "Java Edition 1.21.11");
        drawInfoRow(g, 242, "Mod loader", "NeoForge 21.11.48");
        drawInfoRow(g, 300, "Java", "21");
        drawInfoRow(g, 358, "PocketDroid VM", PocketDroidEngine.isRunning() ? "Running" : "Stopped");
        roundRect(g, 22, 438, 296, 48, 16, 0xFF2B3546);
        g.drawCenteredString(this.font, "Open Android settings", 170, 455, WHITE);
    }

    private void renderAndroid(GuiGraphics g) {
        roundRect(g, 22, 122, 296, 87, 18, 0xFF21384C);
        g.drawString(this.font, "POCKETDROID · ANDROID 17", 39, 140, 0xFFA9D9FF, false);
        g.drawString(this.font, "LineageOS 24 PC build · x86-64", 39, 162, WHITE, false);
        g.drawString(this.font, "Persistent data · automatic first-run tour", 39, 179, MUTED, false);
        drawButton(g, 22, 229, 296, 48, "Boot Android 17", 0xFF347FC0);
        drawButton(g, 22, 289, 296, 44, "Open Android mirror", PANEL);
        drawButton(g, 22, 345, 296, 44, "Stop Android VM", 0xFF773C4C);
        String vmInfo = "VM: " + (PocketDroidEngine.isRunning() ? "Running" : "Stopped")
                + " · Android 17 image: " + (PocketDroidEngine.hasInstallerIso() ? "Ready" : "Not prepared")
                + " · Persistent storage: " + (PocketDroidEngine.hasInstalledAndroid() ? "Ready" : "Missing");
        drawStatus(g, 22, 405, 296, statusMessage.isBlank() ? vmInfo + "\n" + PocketDroidEngine.getStatus() : statusMessage);
    }

    private void renderDiscord(GuiGraphics g) {
        // Discord-inspired layout, but real DMs and calls open in the user's own Discord session.
        roundRect(g, 22, 122, 296, 62, 16, 0xFF252A3D);
        circle(g, 53, 153, 17, PURPLE);
        g.drawCenteredString(this.font, "D", 53, 147, WHITE);
        g.drawString(this.font, "Discord", 80, 142, WHITE, false);
        g.drawString(this.font, "Your account · real messages", 80, 160, MUTED, false);

        g.drawString(this.font, "DIRECT MESSAGES", 28, 204, MUTED, false);
        drawDmRow(g, 22, 220, "Friends", "Your Discord friends and DMs", 0xFF5865F2);
        drawDmRow(g, 22, 281, "Servers", "Communities, channels and voice", 0xFF3E9B9A);
        drawDmRow(g, 22, 342, "Calls", "Voice and video in Discord", 0xFF7889D8);
        drawButton(g, 22, 423, 296, 48, "Open PocketDroid Android", PURPLE);
        drawButton(g, 22, 482, 296, 44, "Open PocketDroid Android", 0xFF343A75);
        drawStatus(g, 22, 540, 296, statusMessage);
    }

    private void drawDmRow(GuiGraphics g, int x, int y, String title, String subtitle, int avatar) {
        roundRect(g, x, y, 296, 51, 14, PANEL);
        circle(g, x + 27, y + 25, 14, avatar);
        g.drawCenteredString(this.font, title.substring(0, 1), x + 27, y + 19, WHITE);
        g.drawString(this.font, title, x + 52, y + 11, WHITE, false);
        g.drawString(this.font, trim(subtitle, 39), x + 52, y + 29, MUTED, false);
    }

    private void renderFaceTime(GuiGraphics g) {
        roundRect(g, 22, 122, 296, 126, 20, 0xFF183E43);
        circle(g, 170, 175, 40, 0xFF217F74);
        g.drawCenteredString(this.font, "F", 170, 167, WHITE);
        g.drawCenteredString(this.font, "FaceTime", 170, 224, WHITE);
        g.drawString(this.font, "JOIN AN APPLE INVITATION", 28, 274, MUTED, false);
        roundRect(g, 22, 296, 296, 54, 14, faceTimeInputFocused ? 0xFF304F58 : PANEL);
        g.drawString(this.font, faceTimeLink.isBlank() ? "Paste FaceTime link here…" : trim(faceTimeLink, 40),
                36, 316, faceTimeLink.isBlank() ? MUTED : WHITE, false);
        drawButton(g, 22, 369, 296, 48, "Join FaceTime call", 0xFF197C68);
        g.drawString(this.font, "A link must be created by an Apple user.", 27, 438, MUTED, false);
        g.drawString(this.font, "Open Chrome inside PocketDroid Android to join.", 27, 456, MUTED, false);
        drawStatus(g, 22, 486, 296, statusMessage);
    }

    private void drawInfoRow(GuiGraphics g, int y, String title, String value) {
        roundRect(g, 22, y, 296, 48, 14, PANEL);
        g.drawString(this.font, title, 37, y + 8, MUTED, false);
        g.drawString(this.font, value, 37, y + 26, WHITE, false);
    }

    private void drawStatus(GuiGraphics g, int x, int y, int width, String message) {
        if (message == null || message.isBlank()) return;
        roundRect(g, x, y, width, 56, 13, 0xFF293747);
        g.drawWordWrap(this.font, Component.literal(message), x + 10, y + 8, width - 20, WHITE);
    }

    private void drawButton(GuiGraphics g, int x, int y, int width, int height, String label, int color) {
        roundRect(g, x, y, width, height, 15, color);
        g.drawCenteredString(this.font, label, x + width / 2, y + height / 2 - 4, WHITE);
    }

    private void drawAppIcon(GuiGraphics g, int x, int y, int size, int color, String glyph, String label) {
        roundRect(g, x, y, size, size, 16, color);
        g.drawCenteredString(this.font, glyph, x + size / 2, y + 16, WHITE);
        g.drawCenteredString(this.font, label, x + size / 2, y + size + 10, WHITE);
    }

    private void drawDockIcon(GuiGraphics g, int x, int y, int size, int color, String glyph) {
        roundRect(g, x, y, size, size, 14, color);
        g.drawCenteredString(this.font, glyph, x + size / 2, y + 14, WHITE);
    }

    private void drawGestureBar(GuiGraphics g) {
        roundRect(g, 137, 614, 66, 5, 3, 0xDDFFFFFF);
    }

    private void drawLargeText(GuiGraphics g, String text, int x, int y, float scale, int color) {
        g.pose().pushMatrix();
        g.pose().translate((float) x, (float) y);
        g.pose().scale(scale, scale);
        g.drawString(this.font, text, 0, 0, color, false);
        g.pose().popMatrix();
    }

    private static void roundRect(GuiGraphics g, int x, int y, int width, int height, int radius, int color) {
        int r = Math.max(0, Math.min(radius, Math.min(width, height) / 2));
        for (int row = 0; row < height; row++) {
            int inset = 0;
            if (r > 0 && row < r) {
                double dy = r - row - 0.5D;
                inset = r - (int) Math.floor(Math.sqrt(Math.max(0.0D, r * r - dy * dy)));
            } else if (r > 0 && row >= height - r) {
                double dy = row - (height - r) + 0.5D;
                inset = r - (int) Math.floor(Math.sqrt(Math.max(0.0D, r * r - dy * dy)));
            }
            if (width - inset * 2 > 0) g.fill(x + inset, y + row, x + width - inset, y + row + 1, color);
        }
    }

    private static void circle(GuiGraphics g, int centerX, int centerY, int radius, int color) {
        for (int y = -radius; y <= radius; y++) {
            int halfWidth = (int) Math.floor(Math.sqrt(Math.max(0, radius * radius - y * y)));
            g.fill(centerX - halfWidth, centerY + y, centerX + halfWidth + 1, centerY + y + 1, color);
        }
    }

    private static String trim(String value, int limit) {
        if (value == null) return "";
        return value.length() <= limit ? value : value.substring(0, Math.max(0, limit - 1)) + "…";
    }

    private boolean hit(double mouseX, double mouseY, int x, int y, int width, int height) {
        int localX = (int) ((mouseX - phoneLeft) / uiScale);
        int localY = (int) ((mouseY - phoneTop) / uiScale);
        return localX >= x && localX < x + width && localY >= y && localY < y + height;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x();
        double mouseY = event.y();
        int button = event.button();
        if (page == Page.MIRROR && button == GLFW.GLFW_MOUSE_BUTTON_1
                && isOrientationControl(mouseX, mouseY)) {
            toggleOrientation();
            return true;
        }
        boolean landscapeMirror = page == Page.MIRROR && landscapeMirrorMode;
        if (button != GLFW.GLFW_MOUSE_BUTTON_1
                || !hit(mouseX, mouseY, landscapeMirror ? 0 : 8, landscapeMirror ? 0 : 8,
                landscapeMirror ? LANDSCAPE_WIDTH : 324, landscapeMirror ? LANDSCAPE_HEIGHT : 624)) {
            return super.mouseClicked(event, doubleClick);
        }
        if (page == Page.MIRROR) {
            PocketDroidEngine.Frame frame = PocketDroidEngine.latestFrame();
            if (frame == null) {
                if (landscapeMirror) {
                    if (hit(mouseX, mouseY, 160, 190, 340, 44)) statusMessage = PocketDroidEngine.startInstalledAndroid();
                } else {
                    if (hit(mouseX, mouseY, 22, 284, 296, 48)) statusMessage = PocketDroidEngine.startInstaller();
                    else if (hit(mouseX, mouseY, 22, 344, 296, 48)) statusMessage = PocketDroidEngine.startInstalledAndroid();
                    else if (hit(mouseX, mouseY, 22, 404, 296, 44)) statusMessage = PocketDroidEngine.stop();
                }
            } else {
                int localX = (int) ((mouseX - phoneLeft) / uiScale);
                int localY = (int) ((mouseY - phoneTop) / uiScale);
                if (landscapeMirror) {
                    updateLandscapeMirrorBounds(frame);
                    if (hit(mouseX, mouseY, landscapeRenderLeft, landscapeRenderTop,
                            landscapeRenderWidth, landscapeRenderHeight)) {
                        float xFraction = (localX - landscapeRenderLeft) / (float) landscapeRenderWidth;
                        float yFraction = (localY - landscapeRenderTop) / (float) landscapeRenderHeight;
                        mirrorButtonMask = 1;
                        PocketDroidEngine.pointerNormalized(xFraction, yFraction, mirrorButtonMask);
                    }
                } else {
                    updateMirrorBounds(frame);
                    if (hit(mouseX, mouseY, mirrorRenderLeft, mirrorRenderTop,
                            mirrorRenderWidth, mirrorRenderHeight)) {
                        float xFraction = (localX - mirrorRenderLeft) / (float) mirrorRenderWidth;
                        float yFraction = (localY - mirrorRenderTop) / (float) mirrorRenderHeight;
                        mirrorButtonMask = 1;
                        PocketDroidEngine.pointerNormalized(xFraction, yFraction, mirrorButtonMask);
                    }
                }
            }
            return true;
        }
        faceTimeInputFocused = false;

        if (page == Page.HOME) {
            if (hit(mouseX, mouseY, 26, 276, 50, 72)) go(Page.CLOCK);
            else if (hit(mouseX, mouseY, 101, 276, 50, 72)) go(Page.MAPS);
            else if (hit(mouseX, mouseY, 176, 276, 50, 72)) go(Page.CALCULATOR);
            else if (hit(mouseX, mouseY, 251, 276, 50, 72)) go(Page.SETTINGS);
            else if (hit(mouseX, mouseY, 26, 372, 50, 72) || hit(mouseX, mouseY, 117, 522, 42, 42)) go(Page.DISCORD);
            else if (hit(mouseX, mouseY, 101, 372, 50, 72) || hit(mouseX, mouseY, 192, 522, 42, 42)) go(Page.FACETIME);
            else if (hit(mouseX, mouseY, 176, 372, 50, 72) || hit(mouseX, mouseY, 267, 522, 42, 42)) go(Page.ANDROID);
            else if (hit(mouseX, mouseY, 251, 372, 50, 72) || hit(mouseX, mouseY, 42, 522, 42, 42)) go(Page.CONTACTS);
            return true;
        }

        if (hit(mouseX, mouseY, 20, 53, 42, 34) || hit(mouseX, mouseY, 137, 610, 66, 12)) {
            go(Page.HOME);
            return true;
        }

        if (page == Page.ANDROID) {
            if (hit(mouseX, mouseY, 22, 229, 296, 48)) launchAndroid();
            else if (hit(mouseX, mouseY, 22, 289, 296, 44)) go(Page.MIRROR);
            else if (hit(mouseX, mouseY, 22, 345, 296, 44)) statusMessage = PocketDroidEngine.stop();
            return true;
        }
        if (page == Page.DISCORD) {
            if (hit(mouseX, mouseY, 22, 423, 296, 48)) openDiscordApp();
            else if (hit(mouseX, mouseY, 22, 482, 296, 44)) openDiscordWeb();
            return true;
        }
        if (page == Page.FACETIME) {
            if (hit(mouseX, mouseY, 22, 296, 296, 54)) {
                faceTimeInputFocused = true;
                return true;
            }
            if (hit(mouseX, mouseY, 22, 369, 296, 48)) joinFaceTime();
            return true;
        }
        if (page == Page.CONTACTS && hit(mouseX, mouseY, 22, 238, 296, 52)) {
            Minecraft.getInstance().setScreen(new ChatScreen("", false));
            return true;
        }
        if (page == Page.SETTINGS && hit(mouseX, mouseY, 22, 438, 296, 48)) {
            go(Page.ANDROID);
            return true;
        }
        if (page == Page.CALCULATOR) handleCalculatorClick(mouseX, mouseY);
        return true;
    }

    private boolean forwardMirrorPointer(double mouseX, double mouseY, int buttonMask) {
        if (page != Page.MIRROR) return false;
        PocketDroidEngine.Frame frame = PocketDroidEngine.latestFrame();
        if (frame == null) return false;
        int localX = (int) ((mouseX - phoneLeft) / uiScale);
        int localY = (int) ((mouseY - phoneTop) / uiScale);
        boolean landscape = landscapeMirrorMode;
        int left, top, width, height;
        if (landscape) {
            updateLandscapeMirrorBounds(frame);
            left = landscapeRenderLeft; top = landscapeRenderTop;
            width = landscapeRenderWidth; height = landscapeRenderHeight;
        } else {
            updateMirrorBounds(frame);
            left = mirrorRenderLeft; top = mirrorRenderTop;
            width = mirrorRenderWidth; height = mirrorRenderHeight;
        }
        if (localX < left || localX >= left + width || localY < top || localY >= top + height) return false;
        float x = (localX - left) / (float) width;
        float y = (localY - top) / (float) height;
        PocketDroidEngine.pointerNormalized(x, y, buttonMask);
        return true;
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        if (page == Page.MIRROR && PocketDroidEngine.latestFrame() != null) {
            forwardMirrorPointer(mouseX, mouseY, mirrorButtonMask);
        }
        super.mouseMoved(mouseX, mouseY);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (page == Page.MIRROR && PocketDroidEngine.latestFrame() != null) {
            if (forwardMirrorPointer(event.x(), event.y(), mirrorButtonMask)) return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (page == Page.MIRROR && mirrorButtonMask != 0) {
            forwardMirrorPointer(event.x(), event.y(), 0);
            mirrorButtonMask = 0;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (page == Page.MIRROR && forwardMirrorPointer(mouseX, mouseY, 0)) {
            PocketDroidEngine.scrollNormalized(scrollY);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void handleCalculatorClick(double mouseX, double mouseY) {
        String[][] keys = {{"7", "8", "9", "/"}, {"4", "5", "6", "*"}, {"1", "2", "3", "-"}, {"C", "0", ".", "+"}};
        for (int row = 0; row < keys.length; row++) {
            for (int col = 0; col < keys[row].length; col++) {
                int x = 22 + col * 75;
                int y = 230 + row * 65;
                if (hit(mouseX, mouseY, x, y, 65, 54)) {
                    String key = keys[row][col];
                    if (key.equals("C")) { calculatorInput = ""; calculatorResult = ""; }
                    else if (calculatorInput.length() < 36) calculatorInput += key;
                    return;
                }
            }
        }
        if (hit(mouseX, mouseY, 22, 500, 296, 48)) calculate();
    }

    private void calculate() {
        try {
            double result = new ExpressionParser(calculatorInput).parse();
            if (!Double.isFinite(result)) throw new IllegalArgumentException("Non-finite result");
            calculatorResult = String.format(Locale.ROOT, "%.8f", result).replaceAll("0+$", "").replaceAll("\\.$", "");
        } catch (RuntimeException exception) {
            calculatorResult = "Invalid expression";
        }
    }

    private void installAndroid() {
        PocketDroidEngine.startInstaller();
        go(Page.MIRROR);
    }

    private void launchAndroid() {
        PocketDroidEngine.startInstalledAndroid();
        go(Page.MIRROR);
    }

    private void openDiscordApp() {
        // Discord is launched by the user inside the running PocketDroid Android guest.
        PocketDroidEngine.startInstalledAndroid();
        go(Page.MIRROR);
    }

    private void openDiscordWeb() {
        // Open the guest itself; its browser and web apps run inside PocketDroid.
        PocketDroidEngine.startInstalledAndroid();
        go(Page.MIRROR);
    }

    private void joinFaceTime() {
        if (faceTimeLink == null || faceTimeLink.isBlank()) {
            statusMessage = "Paste a FaceTime invitation link first.";
            return;
        }
        // FaceTime links are opened manually in the Android browser inside PocketDroid.
        PocketDroidEngine.startInstalledAndroid();
        go(Page.MIRROR);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key();
        int scanCode = event.scancode();
        int modifiers = event.modifiers();
        if (page == Page.MIRROR) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                Minecraft.getInstance().setScreen(null);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_F12) {
                statusMessage = PocketDroidEngine.stop();
                return true;
            }
            int keysym = toVncKeysym(keyCode);
            if (keysym != 0) PocketDroidEngine.key(keysym);
            // CharacterEvent sends actual printable characters, preventing duplicate keystrokes.
            if (keyCode >= GLFW.GLFW_KEY_A && keyCode <= GLFW.GLFW_KEY_Z) return true;
            if (keyCode >= GLFW.GLFW_KEY_0 && keyCode <= GLFW.GLFW_KEY_9) return true;
            return keysym != 0 || super.keyPressed(event);
        }
        if (page == Page.FACETIME && faceTimeInputFocused) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                joinFaceTime();
                faceTimeInputFocused = false;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                if (!faceTimeLink.isEmpty()) faceTimeLink = faceTimeLink.substring(0, faceTimeLink.length() - 1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_V && (modifiers & GLFW.GLFW_MOD_CONTROL) != 0) {
                String clipboard = Minecraft.getInstance().keyboardHandler.getClipboard();
                if (clipboard != null) {
                    String pasted = clipboard.trim();
                    if (pasted.length() <= 512) faceTimeLink = pasted;
                }
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                faceTimeInputFocused = false;
                return true;
            }
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE && page != Page.HOME) {
            go(Page.HOME);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        int codePoint = event.codepoint();
        if (page == Page.MIRROR && Character.isValidCodePoint(codePoint) && !Character.isISOControl(codePoint)) {
            int keysym = codePoint <= 0xFF ? codePoint : (0x01000000 | codePoint);
            PocketDroidEngine.key(keysym);
            return true;
        }
        if (page == Page.FACETIME && faceTimeInputFocused && Character.isValidCodePoint(codePoint)
                && !Character.isISOControl(codePoint) && faceTimeLink.length() < 512) {
            faceTimeLink += new String(Character.toChars(codePoint));
            return true;
        }
        return super.charTyped(event);
    }

    private static int toVncKeysym(int key) {
        return switch (key) {
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> 0xFF0D;
            case GLFW.GLFW_KEY_BACKSPACE -> 0xFF08;
            case GLFW.GLFW_KEY_TAB -> 0xFF09;
            case GLFW.GLFW_KEY_ESCAPE -> 0xFF1B;
            case GLFW.GLFW_KEY_DELETE -> 0xFFFF;
            case GLFW.GLFW_KEY_HOME -> 0xFF50;
            case GLFW.GLFW_KEY_END -> 0xFF57;
            case GLFW.GLFW_KEY_LEFT -> 0xFF51;
            case GLFW.GLFW_KEY_UP -> 0xFF52;
            case GLFW.GLFW_KEY_RIGHT -> 0xFF53;
            case GLFW.GLFW_KEY_DOWN -> 0xFF54;
            case GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT -> 0xFFE1;
            case GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL -> 0xFFE3;
            case GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_KEY_RIGHT_ALT -> 0xFFE9;
            default -> {
                if (key >= GLFW.GLFW_KEY_F1 && key <= GLFW.GLFW_KEY_F12) yield 0xFFBE + key - GLFW.GLFW_KEY_F1;
                yield 0;
            }
        };
    }

    private static final class ExpressionParser {
        private final String input;
        private int cursor;

        private ExpressionParser(String input) {
            this.input = input.replace('×', '*').replace('÷', '/').replace('−', '-');
        }

        double parse() {
            double value = expression();
            whitespace();
            if (cursor != input.length()) throw new IllegalArgumentException("Unexpected input");
            return value;
        }

        private double expression() {
            double value = term();
            while (true) {
                whitespace();
                if (take('+')) value += term();
                else if (take('-')) value -= term();
                else return value;
            }
        }

        private double term() {
            double value = factor();
            while (true) {
                whitespace();
                if (take('*')) value *= factor();
                else if (take('/')) value /= factor();
                else if (take('%')) value %= factor();
                else return value;
            }
        }

        private double factor() {
            whitespace();
            if (take('+')) return factor();
            if (take('-')) return -factor();
            if (take('(')) {
                double value = expression();
                whitespace();
                if (!take(')')) throw new IllegalArgumentException("Missing )");
                return value;
            }
            int start = cursor;
            boolean dot = false;
            while (cursor < input.length()) {
                char c = input.charAt(cursor);
                if (Character.isDigit(c)) cursor++;
                else if (c == '.' && !dot) { dot = true; cursor++; }
                else break;
            }
            if (start == cursor) throw new IllegalArgumentException("Number expected");
            return Double.parseDouble(input.substring(start, cursor));
        }

        private void whitespace() {
            while (cursor < input.length() && Character.isWhitespace(input.charAt(cursor))) cursor++;
        }

        private boolean take(char expected) {
            if (cursor < input.length() && input.charAt(cursor) == expected) {
                cursor++;
                return true;
            }
            return false;
        }
    }
}