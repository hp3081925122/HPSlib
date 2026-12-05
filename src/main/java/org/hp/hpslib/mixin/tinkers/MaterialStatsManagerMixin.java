package org.hp.hpslib.mixin.tinkers;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.hp.hpslib.tinkers.material.HpsMaterialProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import slimeknights.tconstruct.library.materials.stats.MaterialStatsManager;

import java.util.Map;

/** 在匠魂完成材料属性加载前注入由材料三围与属性公式计算得到的字段。 */
@Mixin(value = MaterialStatsManager.class, remap = false)
public abstract class MaterialStatsManagerMixin {
    @Inject(method = "finishLoad(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;)V", at = @At("HEAD"))
    private void hpslib$applyStatFormulas(Map<ResourceLocation, Map<ResourceLocation, JsonObject>> map, ResourceManager manager, CallbackInfo ci) {
        MaterialStatsManager self = (MaterialStatsManager) (Object) this;
        HpsMaterialProperties.applyStats(map, manager, self::getStatType);
    }
}
