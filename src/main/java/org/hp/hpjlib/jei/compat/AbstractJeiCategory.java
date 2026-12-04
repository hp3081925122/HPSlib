package org.hp.hpjlib.jei.compat;

import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

// JEI 配方类别轻量基类，统一封装 RecipeType/IRecipeType 与 getRegistryName/getIdentifier 跨版本差异。
public abstract class AbstractJeiCategory<T> implements IRecipeCategory<T> {
    private final JeiRecipeKey<T> recipeKey;
    private final Component title;
    private final @Nullable IDrawable icon;

    protected AbstractJeiCategory(JeiRecipeKey<T> recipeKey, Component title, @Nullable IDrawable icon) {
        this.recipeKey = Objects.requireNonNull(recipeKey, "recipeKey");
        this.title = Objects.requireNonNull(title, "title");
        this.icon = icon;
    }

    // 返回统一包装后的配方类型键。
    public final JeiRecipeKey<T> getRecipeKey() {
        return recipeKey;
    }

    @Override
    public final RecipeType<T> getRecipeType() {
        return recipeKey.raw();
    }

    @Override
    public Component getTitle() {
        return title;
    }

    @Override
    public @Nullable IDrawable getIcon() {
        return icon;
    }

    @Override
    public final @Nullable ResourceLocation getRegistryName(T recipe) {
        return getRecipeId(recipe);
    }

    // 子类覆写此方法提供稳定配方 ID，由基类桥接到对应 JEI 版本的 getRegistryName 或 getIdentifier。
    protected @Nullable ResourceLocation getRecipeId(T recipe) {
        return null;
    }
}
