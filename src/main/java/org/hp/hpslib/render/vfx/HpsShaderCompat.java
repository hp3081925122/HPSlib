package org.hp.hpslib.render.vfx;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.lang.reflect.Method;
import java.util.Objects;
import java.util.function.Function;

// 跨版本 Iris / Oculus 光影包运行时检测与光影安全 VFX RenderType 工厂（1.21.1 NeoForge）：
// 零硬依赖纯反射检测当前是否启用光影包，并提供绑定 PARTICLES_TARGET 的兼容管线，防止自定义 3D 特效在光影下透明丢失或黑底穿透。
public final class HpsShaderCompat {
    public static final ResourceLocation WHITE_TEXTURE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    private static volatile boolean checked;
    private static volatile Object irisApi;
    private static volatile Method isShaderPackInUse;

    private HpsShaderCompat() {
    }

    // 检测当前是否安装了 Iris / Oculus 且正处于光影包开启状态（缓存反射句柄，零每帧反射查找开销）。
    public static boolean isShaderPackActive() {
        if (!checked) {
            synchronized (HpsShaderCompat.class) {
                if (!checked) {
                    try {
                        Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                        irisApi = apiClass.getMethod("getInstance").invoke(null);
                        isShaderPackInUse = apiClass.getMethod("isShaderPackInUse");
                    } catch (Throwable ignored) {
                        irisApi = null;
                        isShaderPackInUse = null;
                    } finally {
                        checked = true;
                    }
                }
            }
        }
        if (irisApi == null || isShaderPackInUse == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(isShaderPackInUse.invoke(irisApi));
        } catch (Throwable ignored) {
            return false;
        }
    }

    // 光影安全的带贴图双面加法发光管线（走 PARTICLES_TARGET + ENTITY_TRANSLUCENT_EMISSIVE 着色器）。
    public static RenderType additiveGlow(ResourceLocation texture) {
        return Access.SHADER_ADDITIVE.apply(Objects.requireNonNull(texture, "texture"));
    }

    // 光影安全的带贴图双面半透明发光管线。
    public static RenderType translucentEmissive(ResourceLocation texture) {
        return Access.SHADER_TRANSLUCENT.apply(Objects.requireNonNull(texture, "texture"));
    }

    // 光影安全的带贴图双面不透明发光管线（写入深度）。
    public static RenderType solid(ResourceLocation texture) {
        return Access.SHADER_SOLID.apply(Objects.requireNonNull(texture, "texture"));
    }

    private static final class Access extends RenderType {
        private static final Function<ResourceLocation, RenderType> SHADER_ADDITIVE = Util.memoize(texture ->
                create(
                        "hpslib_vfx_shader_additive",
                        DefaultVertexFormat.NEW_ENTITY,
                        VertexFormat.Mode.QUADS,
                        TRANSIENT_BUFFER_SIZE,
                        false,
                        true,
                        CompositeState.builder()
                                .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                                .setTextureState(new TextureStateShard(texture, false, false))
                                .setTransparencyState(LIGHTNING_TRANSPARENCY)
                                .setCullState(NO_CULL)
                                .setLightmapState(LIGHTMAP)
                                .setOverlayState(OVERLAY)
                                .setWriteMaskState(COLOR_WRITE)
                                .setDepthTestState(LEQUAL_DEPTH_TEST)
                                .setOutputState(PARTICLES_TARGET)
                                .createCompositeState(false)
                )
        );

        private static final Function<ResourceLocation, RenderType> SHADER_TRANSLUCENT = Util.memoize(texture ->
                create(
                        "hpslib_vfx_shader_translucent",
                        DefaultVertexFormat.NEW_ENTITY,
                        VertexFormat.Mode.QUADS,
                        TRANSIENT_BUFFER_SIZE,
                        false,
                        true,
                        CompositeState.builder()
                                .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                                .setTextureState(new TextureStateShard(texture, false, false))
                                .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                                .setCullState(NO_CULL)
                                .setLightmapState(LIGHTMAP)
                                .setOverlayState(OVERLAY)
                                .setWriteMaskState(COLOR_WRITE)
                                .setDepthTestState(LEQUAL_DEPTH_TEST)
                                .setOutputState(PARTICLES_TARGET)
                                .createCompositeState(false)
                )
        );

        private static final Function<ResourceLocation, RenderType> SHADER_SOLID = Util.memoize(texture ->
                create(
                        "hpslib_vfx_shader_solid",
                        DefaultVertexFormat.NEW_ENTITY,
                        VertexFormat.Mode.QUADS,
                        TRANSIENT_BUFFER_SIZE,
                        true,
                        false,
                        CompositeState.builder()
                                .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                                .setTextureState(new TextureStateShard(texture, false, false))
                                .setTransparencyState(NO_TRANSPARENCY)
                                .setCullState(NO_CULL)
                                .setLightmapState(LIGHTMAP)
                                .setOverlayState(OVERLAY)
                                .setWriteMaskState(COLOR_DEPTH_WRITE)
                                .setDepthTestState(LEQUAL_DEPTH_TEST)
                                .setOutputState(PARTICLES_TARGET)
                                .createCompositeState(false)
                )
        );

        private Access(String name, VertexFormat format, VertexFormat.Mode mode, int bufferSize,
                       boolean affectsCrumbling, boolean sortOnUpload, Runnable setupState, Runnable clearState) {
            super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setupState, clearState);
        }
    }
}
