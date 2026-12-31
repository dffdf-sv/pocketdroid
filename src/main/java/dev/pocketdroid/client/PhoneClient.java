package dev.pocketdroid.client;

import net.minecraft.client.Minecraft;

public final class PhoneClient {
    private PhoneClient() {}

    public static void open() {
        Minecraft.getInstance().setScreen(new PhoneScreen(PhoneScreen.Page.HOME));
    }
}
