package org.hp.hpjlib.jei.compat;

import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.gui.ingredient.IRecipeSlotDrawable;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.recipe.RecipeIngredientRole;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

// 封装 JEI 槽位物品填充、隐形查询原料与槽位筛选的跨版本兼容方法。
public final class JeiSlotCompat {
    private JeiSlotCompat() {
    }

    // 向槽位添加单个物品栈，屏蔽旧版 addItemStack 与新版 add 签名差异。
    public static IRecipeSlotBuilder addItem(IRecipeSlotBuilder slotBuilder, ItemStack stack) {
        return slotBuilder.add(stack);
    }

    // 向槽位批量添加物品栈列表，逐个调用 JEI 30+ 稳定 add 接口。
    public static IRecipeSlotBuilder addItems(IRecipeSlotBuilder slotBuilder, List<ItemStack> stacks) {
        if (stacks != null) {
            for (ItemStack stack : stacks) {
                if (stack != null && !stack.isEmpty()) {
                    slotBuilder.add(stack);
                }
            }
        }
        return slotBuilder;
    }

    // 添加单个隐形查询入口物品。
    public static void addInvisibleItem(IRecipeLayoutBuilder builder, RecipeIngredientRole role, ItemStack stack) {
        if (stack != null && !stack.isEmpty()) {
            builder.addInvisibleIngredients(role).addItemStacks(List.of(stack));
        }
    }

    // 批量添加隐形查询入口物品。
    public static void addInvisibleItems(IRecipeLayoutBuilder builder, RecipeIngredientRole role, Collection<ItemStack> stacks) {
        if (stacks == null || stacks.isEmpty()) {
            return;
        }
        List<ItemStack> nonEmpty = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) {
            if (stack != null && !stack.isEmpty()) {
                nonEmpty.add(stack);
            }
        }
        if (!nonEmpty.isEmpty()) {
            builder.addInvisibleIngredients(role).addItemStacks(nonEmpty);
        }
    }

    // 按连续命名槽位前缀收集槽位（如 "entity_0" 到 "entity_N"）。
    public static List<IRecipeSlotDrawable> collectSlotsByPrefix(IRecipeExtrasBuilder builder, String prefix, int count) {
        List<IRecipeSlotDrawable> result = new ArrayList<>(Math.max(0, count));
        for (int index = 0; index < count; index++) {
            builder.getRecipeSlots().findSlotByName(prefix + index).ifPresent(result::add);
        }
        return result;
    }

    // 收集所有未在排除名称集合中的配方槽位，方便把剩余槽位整体交给滚动控件。
    public static List<IRecipeSlotDrawable> collectSlotsExcludingNames(IRecipeExtrasBuilder builder, Set<String> excludedNames) {
        List<IRecipeSlotDrawable> result = new ArrayList<>();
        for (IRecipeSlotDrawable slot : builder.getRecipeSlots().getSlots()) {
            String name = slot.getSlotName().orElse("");
            if (!excludedNames.contains(name)) {
                result.add(slot);
            }
        }
        return result;
    }
}
