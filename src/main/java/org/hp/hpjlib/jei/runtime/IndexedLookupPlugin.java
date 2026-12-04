package org.hp.hpjlib.jei.runtime;

import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.advanced.ISimpleRecipeManagerPlugin;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

// 通用倒排索引型 JEI 查询插件基类，按物品建立缓存索引并支持自定义非物品原料扩展查询。
public class IndexedLookupPlugin<T> implements ISimpleRecipeManagerPlugin<T> {
    private final Supplier<List<T>> recipeSupplier;
    private final Function<T, Collection<ItemStack>> itemExtractor;
    private volatile CachedIndex<T> cachedIndex;

    public IndexedLookupPlugin(
            Supplier<List<T>> recipeSupplier,
            Function<T, Collection<ItemStack>> itemExtractor
    ) {
        this.recipeSupplier = Objects.requireNonNull(recipeSupplier, "recipeSupplier");
        this.itemExtractor = Objects.requireNonNull(itemExtractor, "itemExtractor");
    }

    @Override
    public boolean isHandledInput(ITypedIngredient<?> ingredient) {
        return resolveMatches(ingredient) != null;
    }

    @Override
    public boolean isHandledOutput(ITypedIngredient<?> ingredient) {
        return resolveMatches(ingredient) != null;
    }

    @Override
    public List<T> getRecipesForInput(ITypedIngredient<?> ingredient) {
        List<T> matches = resolveMatches(ingredient);
        return matches != null ? matches : List.of();
    }

    @Override
    public List<T> getRecipesForOutput(ITypedIngredient<?> ingredient) {
        List<T> matches = resolveMatches(ingredient);
        return matches != null ? matches : List.of();
    }

    @Override
    public List<T> getAllRecipes() {
        List<T> recipes = recipeSupplier.get();
        return recipes != null ? recipes : List.of();
    }

    // 主动清空缓存索引，供外部在配方数据原地变化时调用。
    public void invalidateCache() {
        this.cachedIndex = null;
    }

    // 子类可覆写此方法，对非 ItemStack 的自定义原料（如群系图标）提供匹配结果；返回 null 表示不处理该原料。
    protected @Nullable List<T> lookupExtraIngredient(ITypedIngredient<?> ingredient, List<T> allRecipes) {
        return null;
    }

    private @Nullable List<T> resolveMatches(ITypedIngredient<?> ingredient) {
        CachedIndex<T> index = getOrBuildIndex();
        List<T> byItem = ingredient.getItemStack()
                .filter(stack -> !stack.isEmpty())
                .map(ItemStack::getItem)
                .map(index.byItem::get)
                .orElse(null);
        if (byItem != null) {
            return byItem;
        }
        return lookupExtraIngredient(ingredient, index.recipes);
    }

    private CachedIndex<T> getOrBuildIndex() {
        List<T> recipes = getAllRecipes();
        CachedIndex<T> snapshot = cachedIndex;
        if (snapshot != null && snapshot.recipes == recipes) {
            return snapshot;
        }
        synchronized (this) {
            snapshot = cachedIndex;
            if (snapshot == null || snapshot.recipes != recipes) {
                cachedIndex = buildIndex(recipes);
            }
            return cachedIndex;
        }
    }

    private CachedIndex<T> buildIndex(List<T> recipes) {
        Map<Item, Set<T>> grouped = new IdentityHashMap<>();
        for (T recipe : recipes) {
            Collection<ItemStack> stacks = itemExtractor.apply(recipe);
            if (stacks == null) {
                continue;
            }
            for (ItemStack stack : stacks) {
                if (stack != null && !stack.isEmpty()) {
                    grouped.computeIfAbsent(stack.getItem(), key -> new LinkedHashSet<>()).add(recipe);
                }
            }
        }
        Map<Item, List<T>> immutable = new IdentityHashMap<>(grouped.size());
        for (Map.Entry<Item, Set<T>> entry : grouped.entrySet()) {
            immutable.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return new CachedIndex<>(recipes, Collections.unmodifiableMap(immutable));
    }

    private record CachedIndex<T>(List<T> recipes, Map<Item, List<T>> byItem) {
    }
}
