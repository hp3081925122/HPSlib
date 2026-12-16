package org.hp.hpslib.creative;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.ItemLike;
import net.neoforged.neoforge.common.Tags;

/** 在客户端初始化的主线程中，为指定创造标签页注册一组互斥的筛选按钮。 */
public final class HpsCreativeTabFilters {
    private static final Map<CreativeModeTab, List<Filter>> TABS = new IdentityHashMap<>();

    private HpsCreativeTabFilters() {}

    /** 名称供界面朗读使用，不显示悬浮提示。匹配时请勿修改传入的物品栈。 */
    public record Filter(Component label, ItemStack icon, Predicate<ItemStack> matches) {
        public Filter {
            Objects.requireNonNull(label);
            Objects.requireNonNull(matches);
            if (icon.isEmpty()) throw new IllegalArgumentException("Empty creative filter icon");
            icon = icon.copy();
        }
    }

    /** 按钮按参数顺序显示。仅处理普通分类页，带独立搜索框的页面继续由原界面管理。 */
    public static void register(ResourceLocation tabId, Filter... filters) {
        CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.get(tabId);
        if (tab == null) throw new IllegalArgumentException("Unknown creative tab: " + tabId);
        if (filters.length == 0) throw new IllegalArgumentException("Missing filters for " + tabId);
        if (TABS.putIfAbsent(tab, List.of(filters)) != null) {
            throw new IllegalStateException("Creative filters already registered for " + tabId);
        }
    }

    public static Filter spawnEggs(ItemLike icon) {
        return new Filter(Component.translatable("hpslib.creative_filter.spawn_eggs"), new ItemStack(icon),
                stack -> stack.getItem() instanceof SpawnEggItem);
    }

    /** 识别常用工具、武器和盔甲，额外物品可用于钩索等不继承原版工具类的道具。 */
    public static Filter tools(ItemLike icon, ItemLike... additional) {
        Set<Item> extra = Arrays.stream(additional).map(ItemLike::asItem).collect(Collectors.toUnmodifiableSet());
        return new Filter(Component.translatable("hpslib.creative_filter.tools"), new ItemStack(icon), stack -> {
            Item item = stack.getItem();
            return stack.is(Tags.Items.TOOLS) || stack.is(Tags.Items.ARMORS)
                    || item instanceof TieredItem || item instanceof ArmorItem || item instanceof ShieldItem
                    || item instanceof ProjectileWeaponItem || item instanceof TridentItem || item instanceof MaceItem
                    || extra.contains(item);
        });
    }

    static int buttonCount() {
        return TABS.values().stream().mapToInt(List::size).max().orElse(0);
    }

    static List<Filter> filtersFor(CreativeModeTab tab) {
        if (tab.getType() != CreativeModeTab.Type.CATEGORY || tab.hasSearchBar()) return List.of();
        return TABS.getOrDefault(tab, List.of());
    }
}
