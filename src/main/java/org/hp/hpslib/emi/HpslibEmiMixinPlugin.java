package org.hp.hpslib.emi;

import net.minecraftforge.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

// 仅在检测到已安装 EMI 模组时启用 HPSlib 的 EMI RecipeScreen Mixin，不引入硬依赖。
public final class HpslibEmiMixinPlugin implements IMixinConfigPlugin {
    private boolean emiLoaded;

    @Override
    public void onLoad(String mixinPackage) {
        LoadingModList modList = LoadingModList.get();
        this.emiLoaded = modList != null && modList.getModFileById("emi") != null;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return emiLoaded;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
