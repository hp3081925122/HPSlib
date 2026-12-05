package org.hp.hpslib.mixin.tinkers;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.hp.hpslib.tinkers.material.HpsMaterialProperties;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import slimeknights.tconstruct.library.materials.stats.MaterialStatsId;
import slimeknights.tconstruct.library.materials.traits.MaterialTraits;
import slimeknights.tconstruct.library.materials.traits.MaterialTraitsManager;

import java.util.Map;

/** 在匠魂完成材料特性加载前注入由属性公式计算得到的特性词条。 */
@Mixin(value = MaterialTraitsManager.class, remap = false)
public abstract class MaterialTraitsManagerMixin {
    @Shadow
    @Final
    private Map<MaterialStatsId, MaterialStatsId> statTypeFallbacks;

    @Inject(method = "finishLoad(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;)V", at = @At("HEAD"))
    private void hpslib$applyTraitFormulas(Map<ResourceLocation, MaterialTraits.Builder> map, ResourceManager manager, CallbackInfo ci) {
        HpsMaterialProperties.applyTraits(map, manager, this.statTypeFallbacks);
    }
}
