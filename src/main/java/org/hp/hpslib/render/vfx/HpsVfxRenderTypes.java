package org.hp.hpslib.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import org.hp.hpslib.Hpslib;

import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

// 跨版本 3D 世界特效 RenderType 工厂与管线统一注册入口（26.3 NeoForge，适配 RenderPearl 管线与 Reverse-Z）：
// 统一注册并缓存带贴图加法发光、传统全亮眼部层、全亮半透明与无贴图纯色发光/半透明管线，下游模组无需重复注册 RenderPipeline。
@EventBusSubscriber(modid = Hpslib.MOD_ID, value = Dist.CLIENT)
public final class HpsVfxRenderTypes {
    private static final RenderPipeline ADDITIVE_GLOW_PIPELINE = RenderPipelines.EYES.toBuilder()
            .withLocation(Identifier.fromNamespaceAndPath(Hpslib.MOD_ID, "pipeline/vfx_additive_glow"))
            .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.LIGHTNING), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_COLOR))
            .withCull(false)
            .build();

    private static final RenderPipeline LEGACY_EYES_PIPELINE = RenderPipelines.EYES.toBuilder()
            .withLocation(Identifier.fromNamespaceAndPath(Hpslib.MOD_ID, "pipeline/vfx_legacy_eyes"))
            .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.ADDITIVE), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_COLOR))
            .build();

    private static final RenderPipeline SOLID_ADDITIVE_GLOW_PIPELINE = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(Hpslib.MOD_ID, "pipeline/vfx_solid_additive_glow"))
            .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.LIGHTNING), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_COLOR))
            .withCull(false)
            .build();

    private static final RenderPipeline SOLID_TRANSLUCENT_PIPELINE = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(Hpslib.MOD_ID, "pipeline/vfx_solid_translucent"))
            .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_COLOR))
            .withCull(false)
            .build();

    private static final Function<Identifier, RenderType> ADDITIVE_GLOW = Util.memoize(texture ->
            RenderType.create(
                    "hpslib_vfx_additive_glow",
                    RenderSetup.builder(ADDITIVE_GLOW_PIPELINE)
                            .withTexture("Sampler0", texture)
                            .createRenderSetup()
            )
    );

    private static final Function<Identifier, RenderType> LEGACY_EYES = Util.memoize(texture ->
            RenderType.create(
                    "hpslib_vfx_legacy_eyes",
                    RenderSetup.builder(LEGACY_EYES_PIPELINE)
                            .withTexture("Sampler0", texture)
                            .createRenderSetup()
            )
    );

    private static final BiFunction<Identifier, Boolean, RenderType> TRANSLUCENT_EMISSIVE = Util.memoize((texture, affectsOutline) ->
            RenderType.create(
                    "hpslib_vfx_translucent_emissive",
                    RenderSetup.builder(RenderPipelines.ENTITY_TRANSLUCENT_EMISSIVE)
                            .setOitPipelines(RenderPipelines.OIT_ENTITY_EMISSIVE)
                            .withTexture("Sampler0", texture)
                            .useOverlay()
                            .affectsCrumbling()
                            .sortOnUpload()
                            .setOutline(affectsOutline ? RenderSetup.OutlineProperty.AFFECTS_OUTLINE : RenderSetup.OutlineProperty.NONE)
                            .createRenderSetup()
            )
    );

    private static final RenderType SOLID_ADDITIVE_GLOW = RenderType.create(
            "hpslib_vfx_solid_additive_glow",
            RenderSetup.builder(SOLID_ADDITIVE_GLOW_PIPELINE).createRenderSetup()
    );

    private static final RenderType SOLID_TRANSLUCENT = RenderType.create(
            "hpslib_vfx_solid_translucent",
            RenderSetup.builder(SOLID_TRANSLUCENT_PIPELINE).sortOnUpload().createRenderSetup()
    );

    private HpsVfxRenderTypes() {
    }

    // 在客户端模组总线注册全部公共 VFX 管线，仅在客户端触发，不影响独立服务端。
    @SubscribeEvent
    public static void onRegisterPipelines(RegisterRenderPipelinesEvent event) {
        event.registerPipeline(ADDITIVE_GLOW_PIPELINE);
        event.registerPipeline(LEGACY_EYES_PIPELINE);
        event.registerPipeline(SOLID_ADDITIVE_GLOW_PIPELINE);
        event.registerPipeline(SOLID_TRANSLUCENT_PIPELINE);
        Hpslib.LOGGER.debug("Registered 4 HPSlib VFX render pipelines");
    }

    // 带贴图双面加法发光（SRC_ALPHA, ONE，不写深度，关闭背面剔除，顶点格式 ENTITY）。
    // 同时兼容透明通道 PNG 与黑底发光贴图，并支持直接通过顶点 alpha 平滑淡出。
    public static RenderType additiveGlow(Identifier texture) {
        return ADDITIVE_GLOW.apply(Objects.requireNonNull(texture, "texture"));
    }

    // 传统全亮眼部/模型发光遮罩层（ONE, ONE，不写深度，开启背面剔除，顶点格式 ENTITY）。
    // 修复 26.x 原版 RenderPipelines.EYES 切换为 TRANSLUCENT 后导致黑底发光贴图发黑的问题。
    public static RenderType legacyEyes(Identifier texture) {
        return LEGACY_EYES.apply(Objects.requireNonNull(texture, "texture"));
    }

    // 带贴图双面全亮半透明（SRC_ALPHA, 1-SRC_ALPHA，不写深度，关闭背面剔除，默认不触发发光描边）。
    public static RenderType translucentEmissive(Identifier texture) {
        return translucentEmissive(texture, false);
    }

    // 带贴图双面全亮半透明，可指定是否参与实体描边通道。
    public static RenderType translucentEmissive(Identifier texture, boolean affectsOutline) {
        return TRANSLUCENT_EMISSIVE.apply(Objects.requireNonNull(texture, "texture"), affectsOutline);
    }

    // 无贴图纯色双面加法发光（SRC_ALPHA, ONE，不写深度，关闭背面剔除，顶点格式 POSITION_COLOR）。
    public static RenderType solidAdditiveGlow() {
        return SOLID_ADDITIVE_GLOW;
    }

    // 无贴图纯色双面半透明（SRC_ALPHA, 1-SRC_ALPHA，不写深度，关闭背面剔除，顶点格式 POSITION_COLOR）。
    public static RenderType solidTranslucent() {
        return SOLID_TRANSLUCENT;
    }

    // 自适应光影检测的带贴图双面加法发光：光影包启用时自动切至光影安全管线，否则走标准加法发光管线。
    public static RenderType autoAdditiveGlow(Identifier texture) {
        return HpsShaderCompat.isShaderPackActive()
                ? HpsShaderCompat.additiveGlow(texture)
                : additiveGlow(texture);
    }

    // 自适应光影检测的带贴图双面全亮半透明：光影包启用时自动切至光影安全管线。
    public static RenderType autoTranslucentEmissive(Identifier texture) {
        return HpsShaderCompat.isShaderPackActive()
                ? HpsShaderCompat.translucentEmissive(texture)
                : translucentEmissive(texture);
    }

    // 显式获取光影安全带贴图加法发光管线。
    public static RenderType shaderSafeAdditiveGlow(Identifier texture) {
        return HpsShaderCompat.additiveGlow(texture);
    }

    // 显式获取光影安全带贴图半透明发光管线。
    public static RenderType shaderSafeTranslucent(Identifier texture) {
        return HpsShaderCompat.translucentEmissive(texture);
    }

    // 显式获取光影安全带贴图不透明发光管线。
    public static RenderType shaderSafeSolid(Identifier texture) {
        return HpsShaderCompat.solid(texture);
    }

    // 向 26.x 的 SubmitNodeCollector / OrderedSubmitNodeCollector 提交自定义特效几何绘制任务。
    public static void submit(
            OrderedSubmitNodeCollector collector,
            PoseStack poseStack,
            RenderType renderType,
            BiConsumer<PoseStack.Pose, VertexConsumer> drawer
    ) {
        Objects.requireNonNull(collector, "collector");
        Objects.requireNonNull(poseStack, "poseStack");
        Objects.requireNonNull(renderType, "renderType");
        Objects.requireNonNull(drawer, "drawer");
        collector.submitCustomGeometry(poseStack, renderType, drawer::accept);
    }

    // 返回已注册的带贴图双面加法发光管线，供需要自定义 RenderSetup（如纹理滚动）的下游模组复用。
    public static RenderPipeline additiveGlowPipeline() {
        return ADDITIVE_GLOW_PIPELINE;
    }

    // 返回已注册的传统全亮眼部发光管线。
    public static RenderPipeline legacyEyesPipeline() {
        return LEGACY_EYES_PIPELINE;
    }

    // 返回已注册的无贴图纯色加法发光管线。
    public static RenderPipeline solidAdditiveGlowPipeline() {
        return SOLID_ADDITIVE_GLOW_PIPELINE;
    }

    // 返回已注册的无贴图纯色半透明管线。
    public static RenderPipeline solidTranslucentPipeline() {
        return SOLID_TRANSLUCENT_PIPELINE;
    }
}
