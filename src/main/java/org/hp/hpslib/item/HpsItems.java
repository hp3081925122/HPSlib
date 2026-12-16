package org.hp.hpslib.item;

import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.hp.hpslib.Hpslib;

/** HPSlib 内置工具物品注册表（仅通过 /give 获取，不加入创造模式物品栏）。 */
public final class HpsItems {
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Hpslib.MOD_ID);

    public static final RegistryObject<Item> DUEL_STICK = ITEMS.register("duel_stick",
            () -> new DuelStickItem(new Item.Properties().stacksTo(1)));

    private HpsItems() {
    }

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }
}
