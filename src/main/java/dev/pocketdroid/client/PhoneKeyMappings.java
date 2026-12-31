package dev.pocketdroid.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.pocketdroid.PocketDroid;
import net.minecraft.client.KeyMapping;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = PocketDroid.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class PhoneKeyMappings {
    public static final KeyMapping OPEN_PHONE = new KeyMapping(
            "key.pocketdroid.open_phone",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_P,
            KeyMapping.Category.MISC
    );

    private PhoneKeyMappings() {}

    @SubscribeEvent
    public static void registerBindings(RegisterKeyMappingsEvent event) {
        event.register(OPEN_PHONE);
    }
}
