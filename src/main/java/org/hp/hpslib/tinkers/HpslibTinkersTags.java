package org.hp.hpslib.tinkers;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import org.hp.hpslib.Hpslib;

/** HPSlib 匠魂模块提供的跨附属物品标签。 */
public final class HpslibTinkersTags {
    /** 匠魂相关物品标签集合。 */
    public static final class Items {
        /** 允许作为结构定位目标的眼睛物品。 */
        public static final TagKey<Item> STRUCTURE_EYES = TagKey.create(
                Registries.ITEM, new ResourceLocation(Hpslib.MOD_ID, "structure_eyes"));

        private Items() {
        }
    }

    private HpslibTinkersTags() {
    }
}
