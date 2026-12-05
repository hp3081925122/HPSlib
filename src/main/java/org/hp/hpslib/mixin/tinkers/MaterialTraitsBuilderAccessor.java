package org.hp.hpslib.mixin.tinkers;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import slimeknights.tconstruct.library.materials.stats.MaterialStatsId;
import slimeknights.tconstruct.library.materials.traits.MaterialTraits;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;

import java.util.List;
import java.util.Map;

/** 访问匠魂材料特性构建器中的默认特性与按属性类型区分的特性映射。 */
@Mixin(value = MaterialTraits.Builder.class, remap = false)
public interface MaterialTraitsBuilderAccessor {
    @Accessor("defaultTraits")
    List<ModifierEntry> hpslib$getDefaultTraits();

    @Accessor("traitsPerStats")
    Map<MaterialStatsId, List<ModifierEntry>> hpslib$getTraitsPerStats();
}
