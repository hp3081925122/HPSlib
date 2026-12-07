package org.hp.hpslib.render.vfx;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.function.Function;

// 跨版本 3D 世界特效 RenderType 工厂（1.21.1 NeoForge）：
// 统一封装带贴图加法发光、传统全亮眼部层、全亮半透明与无贴图纯色发光/半透明管线，屏蔽各 MC 版本的底层构建差异。
public final class HpsVfxRenderTypes {
    private HpsVfxRenderTypes() {
    }

    // 带贴图双面加法发光（SRC_ALPHA, ONE，不写深度，关闭背面剔除，顶点格式 NEW_ENTITY）。
    // 同时兼容透明通道 PNG 与黑底发光贴图，并支持直接通过顶点 alpha 平滑淡出。
    public static RenderType additiveGlow(ResourceLocation texture) {
        return Access.ADDITIVE_GLOW.apply(Objects.requireNonNull(texture, "texture"));
    }

    // 传统全亮眼部/模型发光遮罩层（ONE, ONE，不写深度，开启背面剔除，顶点格式 NEW_ENTITY）。
    // 在 1.21.1 直接复用原版 RenderType.eyes，在 26.x 则还原该混合语义避免黑底贴图发黑。
    public static RenderType legacyEyes(ResourceLocation texture) {
        return RenderType.eyes(Objects.requireNonNull(texture, "texture"));
    }

    // 带贴图双面全亮半透明（SRC_ALPHA, 1-SRC_ALPHA，不写深度，关闭背面剔除，默认不触发发光描边）。
    public static RenderType translucentEmissive(ResourceLocation texture) {
        return translucentEmissive(texture, false);
    }

    // 带贴图双面全亮半透明，可指定是否参与实体描边通道。
    public static RenderType translucentEmissive(ResourceLocation texture, boolean affectsOutline) {
        return RenderType.entityTranslucentEmissive(Objects.requireNonNull(texture, "texture"), affectsOutline);
    }

    // 无贴图纯色双面加法发光（SRC_ALPHA, ONE，不写深度，关闭背面剔除，顶点格式 POSITION_COLOR）。
    public static RenderType solidAdditiveGlow() {
        return Access.SOLID_ADDITIVE_GLOW;
    }

    // 无贴图纯色双面半透明（SRC_ALPHA, 1-SRC_ALPHA，不写深度，关闭背面剔除，顶点格式 POSITION_COLOR）。
    public static RenderType solidTranslucent() {
        return Access.SOLID_TRANSLUCENT;
    }

    // 自适应光影检测的带贴图双面加法发光：光影包启用时自动切至光影安全管线，否则走标准加法发光管线。
    public static RenderType autoAdditiveGlow(ResourceLocation texture) {
        return HpsShaderCompat.isShaderPackActive()
                ? HpsShaderCompat.additiveGlow(texture)
                : additiveGlow(texture);
    }

    // 自适应光影检测的带贴图双面全亮半透明：光影包启用时自动切至光影安全管线。
    public static RenderType autoTranslucentEmissive(ResourceLocation texture) {
        return HpsShaderCompat.isShaderPackActive()
                ? HpsShaderCompat.translucentEmissive(texture)
                : translucentEmissive(texture);
    }

    // 显式获取光影安全带贴图加法发光管线。
    public static RenderType shaderSafeAdditiveGlow(ResourceLocation texture) {
        return HpsShaderCompat.additiveGlow(texture);
    }

    // 显式获取光影安全带贴图半透明发光管线。
    public static RenderType shaderSafeTranslucent(ResourceLocation texture) {
        return HpsShaderCompat.translucentEmissive(texture);
    }

    // 显式获取光影安全带贴图不透明发光管线。
    public static RenderType shaderSafeSolid(ResourceLocation texture) {
        return HpsShaderCompat.solid(texture);
    }

    // 通过内部子类访问 RenderType 与 RenderStateShard 的受保护构建入口。
    private static final class Access extends RenderType {
        private static final Function<ResourceLocation, RenderType> ADDITIVE_GLOW = Util.memoize(texture ->
                create(
                        "hpslib_vfx_additive_glow",
                        DefaultVertexFormat.NEW_ENTITY,
                        VertexFormat.Mode.QUADS,
                        TRANSIENT_BUFFER_SIZE,
                        false,
                        false,
                        CompositeState.builder()
                                .setShaderState(RENDERTYPE_EYES_SHADER)
                                .setTextureState(new TextureStateShard(texture, false, false))
                                .setTransparencyState(LIGHTNING_TRANSPARENCY)
                                .setCullState(NO_CULL)
                                .setWriteMaskState(COLOR_WRITE)
                                .setDepthTestState(LEQUAL_DEPTH_TEST)
                                .createCompositeState(false)
                )
        );

        private static final RenderType SOLID_ADDITIVE_GLOW = create(
                "hpslib_vfx_solid_additive_glow",
                DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.QUADS,
                TRANSIENT_BUFFER_SIZE,
                false,
                false,
                CompositeState.builder()
                        .setShaderState(POSITION_COLOR_SHADER)
                        .setTransparencyState(LIGHTNING_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .setDepthTestState(LEQUAL_DEPTH_TEST)
                        .createCompositeState(false)
        );

        private static final RenderType SOLID_TRANSLUCENT = create(
                "hpslib_vfx_solid_translucent",
                DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.QUADS,
                TRANSIENT_BUFFER_SIZE,
                false,
                true,
                CompositeState.builder()
                        .setShaderState(POSITION_COLOR_SHADER)
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .setDepthTestState(LEQUAL_DEPTH_TEST)
                        .createCompositeState(false)
        );

        private Access(String name, VertexFormat format, VertexFormat.Mode mode, int bufferSize,
                       boolean affectsCrumbling, boolean sortOnUpload, Runnable setupState, Runnable clearState) {
            super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setupState, clearState);
        }
    }
}
