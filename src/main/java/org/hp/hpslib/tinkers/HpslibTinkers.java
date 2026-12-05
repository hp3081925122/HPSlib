package org.hp.hpslib.tinkers;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.hp.hpslib.Hpslib;
import org.hp.hpslib.tinkers.material.MaterialPropertiesNetwork;
import org.hp.hpslib.tinkers.material.MaterialPropertiesTooltip;
import org.hp.hpslib.tinkers.structure.StructureEyeModifier;
import org.hp.hpslib.tinkers.structure.StructureEyeModifierRecipe;
import org.hp.hpslib.tinkers.structure.StructureEyeRegistry;
import slimeknights.mantle.recipe.helper.LoadableRecipeSerializer;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.modifiers.ModifierManager;

/** HPSlib 的匠魂可选集成入口，仅在检测到安装匠魂与 Mantle 时初始化。 */
public final class HpslibTinkers {
    /** HPSlib 提供的通用结构定位词条 ID。 */
    public static final ModifierId STRUCTURE_EYE_MODIFIER = new ModifierId(Hpslib.MOD_ID, "structure_eye");
    /** 注册动态结构定位升级配方序列化器。 */
    private static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(ForgeRegistries.Keys.RECIPE_SERIALIZERS, Hpslib.MOD_ID);
    /** 结构定位升级配方的序列化器注册对象。 */
    public static final RegistryObject<RecipeSerializer<StructureEyeModifierRecipe>> STRUCTURE_EYE_RECIPE_SERIALIZER =
            RECIPE_SERIALIZERS.register("structure_eye", () -> LoadableRecipeSerializer.of(
                    StructureEyeModifierRecipe.LOADER));

    private HpslibTinkers() {
    }

    /** 初始化匠魂通用词条、配方序列化器、材料三围同步网络与客户端提示框。 */
    public static void init(IEventBus modEventBus) {
        RECIPE_SERIALIZERS.register(modEventBus);
        modEventBus.addListener(HpslibTinkers::registerModifiers);
        MaterialPropertiesNetwork.register();
        StructureEyeRegistry.register(
                new ResourceLocation("minecraft", "ender_eye"),
                StructureTags.EYE_OF_ENDER_LOCATED,
                "structure_eye.hpslib.target.ender_eye");
        if (FMLEnvironment.dist == Dist.CLIENT) {
            MaterialPropertiesTooltip.register();
        }
    }

    /** 注册所有由 HPSlib 匠魂模块自身提供的静态匠魂词条。 */
    private static void registerModifiers(ModifierManager.ModifierRegistrationEvent event) {
        event.registerStatic(STRUCTURE_EYE_MODIFIER, new StructureEyeModifier());
    }
}
