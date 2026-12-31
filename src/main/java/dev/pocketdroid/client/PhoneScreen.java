package dev.pocketdroid.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class PhoneScreen extends Screen {
    public enum Page { HOME, CLOCK, MAPS, CALCULATOR, CONTACTS, SETTINGS, ANDROID }

    private static final int OUTER = 0xFF17191F;
    private static final int SCREEN = 0xFF10151D;
    private static final int ACCENT = 0xFF9BE15D;
    private static final int TEXT = 0xFFF2F5F7;
    private static final int MUTED = 0xFF9BA8B4;

    private final Page page;
    private EditBox calculatorInput;
    private String calculatorResult = "";
    private String androidStatus = "";

    public PhoneScreen() {
        this(Page.HOME);
    }

    public PhoneScreen(Page page) {
        super(Component.literal("PocketDroid"));
        this.page = page;
    }

    @Override
    protected void init() {
        super.init();
        int phoneWidth = 244;
        int phoneHeight = 390;
        int left = (this.width - phoneWidth) / 2;
        int top = (this.height - phoneHeight) / 2;
        int displayLeft = left + 13;
        int displayTop = top + 30;
        int displayWidth = phoneWidth - 26;

        if (page == Page.HOME) {
            addAppButton("Clock", Page.CLOCK, displayLeft + 10, displayTop + 105);
            addAppButton("Maps", Page.MAPS, displayLeft + 91, displayTop + 105);
            addAppButton("Calculator", Page.CALCULATOR, displayLeft + 10, displayTop + 166);
            addAppButton("Contacts", Page.CONTACTS, displayLeft + 91, displayTop + 166);
            addAppButton("Settings", Page.SETTINGS, displayLeft + 10, displayTop + 227);
            addAppButton("Android OS", Page.ANDROID, displayLeft + 91, displayTop + 227);
        } else {
            addRenderableWidget(Button.builder(Component.literal("‹  Home"), button -> go(Page.HOME))
                    .bounds(displayLeft + 8, displayTop + 8, 76, 22).build());
        }

        if (page == Page.ANDROID) {
            addRenderableWidget(Button.builder(Component.literal("Start real Android"), button -> launchAndroid())
                    .bounds(displayLeft + 9, displayTop + 108, displayWidth - 18, 28).build());
            addRenderableWidget(Button.builder(Component.literal("Check installed devices"), button -> checkAndroidDevices())
                    .bounds(displayLeft + 9, displayTop + 143, displayWidth - 18, 24).build());
        }

        if (page == Page.CONTACTS) {
            addRenderableWidget(Button.builder(Component.literal("Open Minecraft chat"), button ->
                    Minecraft.getInstance().setScreen(new ChatScreen("", false)))
                    .bounds(displayLeft + 9, displayTop + 204, displayWidth - 18, 25).build());
        }

        if (page == Page.CALCULATOR) {
            calculatorInput = new EditBox(this.font, displayLeft + 9, displayTop + 100,
                    displayWidth - 18, 24, Component.literal("Expression"));
            calculatorInput.setMaxLength(80);
            calculatorInput.setHint(Component.literal("e.g. 125 * 1.2 + 4"));
            addRenderableWidget(calculatorInput);
            addRenderableWidget(Button.builder(Component.literal("Calculate"), button -> calculate())
                    .bounds(displayLeft + 9, displayTop + 133, displayWidth - 18, 25).build());
        }
    }

    private void addAppButton(String label, Page target, int x, int y) {
        addRenderableWidget(Button.builder(Component.literal(label), button -> go(target))
                .bounds(x, y, 72, 49).build());
    }

    private void go(Page target) {
        Minecraft.getInstance().setScreen(new PhoneScreen(target));
    }

    private void calculate() {
        if (calculatorInput == null) return;
        try {
            double value = new ExpressionParser(calculatorInput.getValue()).parse();
            if (!Double.isFinite(value)) throw new IllegalArgumentException("Result is not finite");
            calculatorResult = String.format(Locale.ROOT, "%.8f", value)
                    .replaceAll("0+$", "").replaceAll("\\.$", "");
        } catch (RuntimeException exception) {
            calculatorResult = "Invalid expression";
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Avoid the vanilla blur pass: newer GUI render states allow blur only once per frame,
        // and other screens/mods may already have requested it. A dim overlay is stable.
        graphics.fill(0, 0, this.width, this.height, 0xC8101319);
        int phoneWidth = 244;
        int phoneHeight = 390;
        int left = (this.width - phoneWidth) / 2;
        int top = (this.height - phoneHeight) / 2;
        int displayLeft = left + 13;
        int displayTop = top + 30;
        int displayWidth = phoneWidth - 26;
        int displayHeight = phoneHeight - 43;

        graphics.fill(left, top, left + phoneWidth, top + phoneHeight, OUTER);
        graphics.fill(displayLeft, displayTop, displayLeft + displayWidth, displayTop + displayHeight, SCREEN);
        graphics.fill(left + 92, top + 8, left + 152, top + 13, 0xFF06080B);
        graphics.fill(displayLeft + 8, displayTop + 6, displayLeft + 30, displayTop + 8, ACCENT);
        graphics.drawString(this.font, "POCKETDROID", displayLeft + 8, displayTop + 18, TEXT, false);
        graphics.drawString(this.font, LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")),
                displayLeft + displayWidth - 43, displayTop + 18, MUTED, false);
        graphics.fill(displayLeft + 8, displayTop + 39, displayLeft + displayWidth - 8, displayTop + 40, 0xFF33404E);

        switch (page) {
            case HOME -> renderHome(graphics, displayLeft, displayTop, displayWidth);
            case CLOCK -> renderClock(graphics, displayLeft, displayTop, displayWidth);
            case MAPS -> renderMaps(graphics, displayLeft, displayTop, displayWidth);
            case CALCULATOR -> renderCalculator(graphics, displayLeft, displayTop, displayWidth);
            case CONTACTS -> renderContacts(graphics, displayLeft, displayTop, displayWidth);
            case SETTINGS -> renderSettings(graphics, displayLeft, displayTop, displayWidth);
            case ANDROID -> renderAndroid(graphics, displayLeft, displayTop, displayWidth);
        }

        graphics.drawCenteredString(this.font, "●  ●  ●", this.width / 2, top + phoneHeight - 17, 0xFF7C8793);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderHome(GuiGraphics graphics, int x, int y, int width) {
        Player player = Minecraft.getInstance().player;
        String greeting = player == null ? "Welcome" : "Hello, " + player.getName().getString();
        graphics.drawString(this.font, greeting, x + 10, y + 58, TEXT, false);
        graphics.drawString(this.font, "Your world, in your pocket.", x + 10, y + 73, MUTED, false);
        graphics.fill(x + 9, y + 90, x + width - 9, y + 96, ACCENT);
        graphics.drawCenteredString(this.font, "APPS", x + width / 2, y + 215, MUTED);
        graphics.drawCenteredString(this.font, "Real Android via your PC emulator", x + width / 2, y + 294, 0xFF82909D);
    }

    private void renderClock(GuiGraphics graphics, int x, int y, int width) {
        graphics.drawString(this.font, "Clock", x + 10, y + 64, ACCENT, false);
        graphics.drawCenteredString(this.font, LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")),
                x + width / 2, y + 112, TEXT);
        Level level = Minecraft.getInstance().level;
        if (level != null) {
            long ticks = Math.floorMod(level.getDayTime(), 24000L);
            long hours = (ticks * 24L / 24000L) % 24L;
            long minutes = (ticks * 1440L / 24000L) % 60L;
            graphics.drawCenteredString(this.font, String.format(Locale.ROOT, "World time  %02d:%02d", hours, minutes),
                    x + width / 2, y + 153, MUTED);
            graphics.drawCenteredString(this.font, "Day " + (level.getDayTime() / 24000L + 1),
                    x + width / 2, y + 171, MUTED);
        } else {
            graphics.drawCenteredString(this.font, "Join a world for its time", x + width / 2, y + 153, MUTED);
        }
    }

    private void renderMaps(GuiGraphics graphics, int x, int y, int width) {
        graphics.drawString(this.font, "Maps & compass", x + 10, y + 64, ACCENT, false);
        Player player = Minecraft.getInstance().player;
        if (player == null) {
            graphics.drawString(this.font, "No world is currently loaded.", x + 10, y + 100, MUTED, false);
            return;
        }
        BlockPos pos = player.blockPosition();
        Direction facing = player.getDirection();
        graphics.drawString(this.font, "POSITION", x + 10, y + 102, MUTED, false);
        graphics.drawString(this.font, "X  " + pos.getX(), x + 10, y + 121, TEXT, false);
        graphics.drawString(this.font, "Y  " + pos.getY(), x + 10, y + 138, TEXT, false);
        graphics.drawString(this.font, "Z  " + pos.getZ(), x + 10, y + 155, TEXT, false);
        graphics.drawString(this.font, "FACING", x + 10, y + 190, MUTED, false);
        graphics.drawCenteredString(this.font, facing.getName().toUpperCase(Locale.ROOT), x + width / 2, y + 214, ACCENT);
        graphics.drawString(this.font, "DIMENSION", x + 10, y + 245, MUTED, false);
        graphics.drawString(this.font, player.level().dimension().identifier().toString(), x + 10, y + 263, TEXT, false);
    }

    private void renderCalculator(GuiGraphics graphics, int x, int y, int width) {
        graphics.drawString(this.font, "Calculator", x + 10, y + 64, ACCENT, false);
        graphics.drawString(this.font, "Supports +  −  ×  ÷  and brackets", x + 10, y + 83, MUTED, false);
        if (!calculatorResult.isEmpty()) {
            graphics.drawString(this.font, "RESULT", x + 10, y + 176, MUTED, false);
            graphics.drawString(this.font, calculatorResult, x + 10, y + 195, TEXT, false);
        }
    }

    private void renderContacts(GuiGraphics graphics, int x, int y, int width) {
        graphics.drawString(this.font, "Contacts", x + 10, y + 64, ACCENT, false);
        Player player = Minecraft.getInstance().player;
        graphics.drawString(this.font, "PLAYER", x + 10, y + 105, MUTED, false);
        graphics.drawString(this.font, player == null ? "Offline" : player.getName().getString(), x + 10, y + 124, TEXT, false);
        graphics.drawString(this.font, "Minecraft player profile", x + 10, y + 164, MUTED, false);
        graphics.drawString(this.font, "Use the button below for chat", x + 10, y + 182, MUTED, false);
    }

    private void renderSettings(GuiGraphics graphics, int x, int y, int width) {
        graphics.drawString(this.font, "Settings", x + 10, y + 64, ACCENT, false);
        graphics.drawString(this.font, "Device", x + 10, y + 105, MUTED, false);
        graphics.drawString(this.font, "PocketDroid 1.1.1", x + 10, y + 124, TEXT, false);
        graphics.drawString(this.font, "Android emulator bridge", x + 10, y + 143, TEXT, false);
        graphics.drawString(this.font, "NeoForge 1.21.11 · Java 21", x + 10, y + 162, TEXT, false);
        graphics.drawString(this.font, AndroidEmulatorManager.findSdk().isPresent()
                ? "Android SDK detected" : "Android SDK not detected", x + 10, y + 202,
                AndroidEmulatorManager.findSdk().isPresent() ? ACCENT : MUTED, false);
    }

    private void renderAndroid(GuiGraphics graphics, int x, int y, int width) {
        graphics.drawString(this.font, "Real Android emulator", x + 10, y + 64, ACCENT, false);
        graphics.drawString(this.font, "Runs the official Android OS", x + 10, y + 84, TEXT, false);
        graphics.drawString(this.font, "in a separate desktop window.", x + 10, y + 101, TEXT, false);
        graphics.drawString(this.font, "Install Android Studio and an AVD", x + 10, y + 183, MUTED, false);
        graphics.drawString(this.font, "to run actual Android apps and APKs.", x + 10, y + 199, MUTED, false);
        if (!androidStatus.isBlank()) {
            graphics.drawWordWrap(this.font, Component.literal(androidStatus), x + 10, y + 234,
                    width - 20, androidStatus.startsWith("Started") ? ACCENT : TEXT);
        }
    }

    private void launchAndroid() {
        AndroidEmulatorManager.LaunchResult result = AndroidEmulatorManager.launchConfiguredOrFirstAvd();
        androidStatus = result.message();
    }

    private void checkAndroidDevices() {
        try {
            var avds = AndroidEmulatorManager.listAvds();
            androidStatus = avds.isEmpty() ? "No AVDs found. Create one in Android Studio Device Manager."
                    : "Available Android devices: " + String.join(", ", avds);
        } catch (Exception exception) {
            androidStatus = exception.getMessage() == null ? "Could not detect Android devices." : exception.getMessage();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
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
