package org.hp.hpslib.jei.runtime;

import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.runtime.IJeiRuntime;
import org.hp.hpslib.Hpslib;
import org.hp.hpslib.jei.compat.JeiRecipeKey;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

// 统一托管 JEI 运行时配方热同步：校验类别已注册、先隐藏旧批次防重复、清理销毁态引用。
public final class RuntimeRecipeSync<T> {
    private final JeiRecipeKey<T> recipeKey;
    private volatile IJeiRuntime jeiRuntime;
    private volatile List<T> registeredRecipes = List.of();

    public RuntimeRecipeSync(JeiRecipeKey<T> recipeKey) {
        this.recipeKey = Objects.requireNonNull(recipeKey, "recipeKey");
    }

    // 在 IModPlugin.registerRecipes 中调用，登记首批已注册配方。
    public synchronized void markRegistered(Collection<T> initialRecipes) {
        this.registeredRecipes = initialRecipes == null || initialRecipes.isEmpty()
                ? List.of()
                : List.copyOf(initialRecipes);
    }

    // 在 IModPlugin.onRuntimeAvailable 中调用，绑定当前 JEI 运行时实例。
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        this.jeiRuntime = runtime;
    }

    // 在 IModPlugin.onRuntimeUnavailable 中调用，释放失效的 JEI 运行时引用。
    public synchronized void onRuntimeUnavailable() {
        this.jeiRuntime = null;
        this.registeredRecipes = List.of();
    }

    // 获取当前可用的 JEI 运行时实例。
    public Optional<IJeiRuntime> getRuntime() {
        return Optional.ofNullable(jeiRuntime);
    }

    // 返回当前已登记的配方快照数量。
    public int getRegisteredCount() {
        return registeredRecipes.size();
    }

    // 用新配方批次安全替换已注册配方（先隐藏旧批次再添加新批次），返回是否执行了同步。
    public synchronized boolean replaceRecipes(Collection<T> newRecipes) {
        IJeiRuntime runtime = this.jeiRuntime;
        if (runtime == null) {
            return false;
        }
        IRecipeManager recipeManager = runtime.getRecipeManager();
        if (recipeManager.getRecipeType(recipeKey.id()).isEmpty()) {
            Hpslib.LOGGER.error("JEI recipe category {} is not registered, skipping runtime recipe refresh", recipeKey.id());
            return false;
        }
        if (!registeredRecipes.isEmpty()) {
            recipeManager.hideRecipes(recipeKey.raw(), registeredRecipes);
            registeredRecipes = List.of();
        }
        List<T> next = newRecipes == null || newRecipes.isEmpty() ? List.of() : List.copyOf(newRecipes);
        if (!next.isEmpty()) {
            recipeManager.addRecipes(recipeKey.raw(), next);
            registeredRecipes = next;
        }
        return true;
    }

    // 仅在尚未登记任何配方时向运行时补充注册配方，适用于数据晚于 JEI 初始化到达的场景。
    public synchronized boolean addRecipesIfEmpty(Collection<T> recipes) {
        if (!registeredRecipes.isEmpty() || recipes == null || recipes.isEmpty()) {
            return false;
        }
        return replaceRecipes(recipes);
    }
}
