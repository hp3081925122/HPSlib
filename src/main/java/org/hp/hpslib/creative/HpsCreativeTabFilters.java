package org.hp.hpslib.creative;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.ItemLike;
import net.neoforged.neoforge.common.Tags;

/** 在客户端主线程为创造标签页注册类型筛选，也可以额外提供一组独立的分组筛选。 */
public final class HpsCreativeTabFilters {
    private static final Map<CreativeModeTab, Layout> TABS = new IdentityHashMap<>();

    record Layout(Component title, List<Filter> groups, List<Filter> types) {
        int buttonCount() {
            return types.size() + (groups.isEmpty() ? 0 : 1 + groups.size());
        }
    }

    private HpsCreativeTabFilters() {}

    /**
     * 名称用于界面朗读和悬浮提示。匹配时请勿修改传入的物品栈。
     * 26.x 中默认物品组件在世界加载后才绑定，图标通过 Supplier 延迟到界面打开时再创建，避免 FMLClientSetupEvent 阶段构造 ItemStack 崩溃。
     */
    public record Filter(Component label, Supplier<ItemStack> icon, Predicate<ItemStack> matches) {
        public Filter {
            Objects.requireNonNull(label);
            Objects.requireNonNull(icon);
            Objects.requireNonNull(matches);
        }

        /** 直接传入物品作为延迟图标，注册阶段不构造 ItemStack，避免组件未绑定异常。 */
        public Filter(Component label, ItemLike icon, Predicate<ItemStack> matches) {
            this(label, itemIcon(icon), matches);
        }

        /** 兼容已有物品栈图标的重载；仅在默认组件已绑定后使用。 */
        public Filter(Component label, ItemStack icon, Predicate<ItemStack> matches) {
            this(label, stackIcon(icon), matches);
        }

        ItemStack createIcon() {
            ItemStack stack = Objects.requireNonNull(icon.get(), "Null creative filter icon");
            if (stack.isEmpty()) throw new IllegalStateException("Empty creative filter icon");
            return stack.copy();
        }
    }

    private static Supplier<ItemStack> itemIcon(ItemLike icon) {
        Item item = Objects.requireNonNull(icon).asItem();
        if (item == Items.AIR) throw new IllegalArgumentException("Empty creative filter icon");
        return () -> new ItemStack(item);
    }

    private static Supplier<ItemStack> stackIcon(ItemStack icon) {
        if (icon.isEmpty()) throw new IllegalArgumentException("Empty creative filter icon");
        ItemStack copy = icon.copy();
        return copy::copy;
    }

    /** 按钮按参数顺序显示。仅处理普通分类页，带独立搜索框的页面继续由原界面管理。 */
    public static void register(Identifier tabId, Filter... filters) {
        registerGrouped(tabId, Component.empty(), List.of(), filters);
    }

    /** 分组与类型分别单选，结果取交集。传入空分组时保留原来的单层布局。 */
    public static void registerGrouped(Identifier tabId, Component title, List<Filter> groups, Filter... filters) {
        CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.getValue(tabId);
        if (tab == null) throw new IllegalArgumentException("Unknown creative tab: " + tabId);
        if (filters.length == 0) throw new IllegalArgumentException("Missing filters for " + tabId);
        Layout layout = new Layout(Objects.requireNonNull(title), List.copyOf(groups), List.of(filters));
        if (TABS.putIfAbsent(tab, layout) != null) {
            throw new IllegalStateException("Creative filters already registered for " + tabId);
        }
    }

    public static Filter spawnEggs(ItemLike icon) {
        return new Filter(Component.translatable("hpslib.creative_filter.spawn_eggs"), icon,
                stack -> stack.getItem() instanceof SpawnEggItem);
    }

    /** 识别常用工具、武器和盔甲，额外物品可用于钩索等不具备原版工具组件的道具。 */
    public static Filter tools(ItemLike icon, ItemLike... additional) {
        Set<Item> extra = Arrays.stream(additional).map(ItemLike::asItem).collect(Collectors.toUnmodifiableSet());
        return new Filter(Component.translatable("hpslib.creative_filter.tools"), icon, stack -> {
            Item item = stack.getItem();
            Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
            boolean armor = equippable != null && equippable.slot().isArmor() && stack.isDamageableItem();
            return stack.is(Tags.Items.TOOLS) || stack.is(Tags.Items.ARMORS)
                    || stack.is(Tags.Items.MELEE_WEAPON_TOOLS) || stack.is(Tags.Items.RANGED_WEAPON_TOOLS)
                    || stack.is(Tags.Items.MINING_TOOL_TOOLS)
                    || stack.has(DataComponents.TOOL) || stack.has(DataComponents.WEAPON)
                    || stack.has(DataComponents.PIERCING_WEAPON) || stack.has(DataComponents.KINETIC_WEAPON)
                    || armor || item instanceof ShieldItem || item instanceof ProjectileWeaponItem
                    || item instanceof TridentItem || item instanceof MaceItem
                    || extra.contains(item);
        });
    }

    static int buttonCount() {
        return TABS.values().stream().mapToInt(Layout::buttonCount).max().orElse(0);
    }

    static Layout filtersFor(CreativeModeTab tab) {
        if (tab.getType() != CreativeModeTab.Type.CATEGORY || tab.hasSearchBar()) return null;
        return TABS.get(tab);
    }
}
