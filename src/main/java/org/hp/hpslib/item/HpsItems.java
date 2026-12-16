package org.hp.hpslib.item;

import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.hp.hpslib.Hpslib;

/** HPSlib 内置工具物品注册表（仅通过 /give 获取，不加入创造模式物品栏）。 */
public final class HpsItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Hpslib.MOD_ID);

    public static final DeferredItem<DuelStickItem> DUEL_STICK = ITEMS.registerItem(
            "duel_stick", DuelStickItem::new, new Item.Properties().stacksTo(1));

    private HpsItems() {
    }

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }
}
