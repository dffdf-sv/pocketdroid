package dev.pocketdroid.item;

import dev.pocketdroid.PocketDroid;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(PocketDroid.MOD_ID);

    public static final DeferredItem<PhoneItem> ANDROID_PHONE = ITEMS.registerItem(
            "android_phone",
            PhoneItem::new,
            properties -> properties.stacksTo(1).rarity(net.minecraft.world.item.Rarity.RARE)
    );

    private ModItems() {}
}
