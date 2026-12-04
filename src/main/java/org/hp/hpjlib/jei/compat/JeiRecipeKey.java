package org.hp.hpjlib.jei.compat;

import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.advanced.ISimpleRecipeManagerPlugin;
import mezz.jei.api.registration.IAdvancedRegistration;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Objects;

// 包装 JEI 配方类型，屏蔽 JEI 15/19/29（RecipeType）与 JEI 30+（IRecipeType）的类型与注册方法差异。
public final class JeiRecipeKey<T> {
    private final RecipeType<T> rawType;

    private JeiRecipeKey(RecipeType<T> rawType) {
        this.rawType = Objects.requireNonNull(rawType, "rawType");
    }

    // 使用命名空间、路径与配方类创建统一的配方类型键。
    public static <T> JeiRecipeKey<T> create(String namespace, String path, Class<? extends T> recipeClass) {
        return new JeiRecipeKey<>(RecipeType.create(namespace, path, recipeClass));
    }

    // 返回该配方类型的唯一资源标识。
    public ResourceLocation id() {
        return rawType.getUid();
    }

    // 返回底层原生 JEI RecipeType，仅在需要直接与 JEI API 交互时使用。
    public RecipeType<T> raw() {
        return rawType;
    }

    // 注册该类别下的配方列表。
    public void registerRecipes(IRecipeRegistration registration, List<T> recipes) {
        registration.addRecipes(rawType, recipes);
    }

    // 注册针对该类别的简化配方查询插件，统一屏蔽 addTypedRecipeManagerPlugin 与 addSimpleRecipeManagerPlugin 差异。
    public void registerLookupPlugin(IAdvancedRegistration registration, ISimpleRecipeManagerPlugin<T> plugin) {
        registration.addTypedRecipeManagerPlugin(rawType, plugin);
    }

    // 为该类别注册一个物品形态的工作台催化剂。
    public void registerCatalyst(IRecipeCatalystRegistration registration, ItemStack stack) {
        if (stack != null && !stack.isEmpty()) {
            registration.addRecipeCatalyst(stack, rawType);
        }
    }
}
