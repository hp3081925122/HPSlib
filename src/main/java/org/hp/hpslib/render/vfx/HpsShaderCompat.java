package org.hp.hpslib.render.vfx;

import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.lang.reflect.Method;
import java.util.Objects;
import java.util.function.Function;

// 跨版本 Iris / Oculus 光影包运行时检测与光影安全 VFX RenderType 工厂（26.1.2 / 26.2 NeoForge）：
// 零硬依赖纯反射检测当前是否启用光影包，并提供绑定 ITEM_ENTITY_TARGET 的兼容管线，防止自定义 3D 特效在光影下透明丢失。
public final class HpsShaderCompat {
    public static final Identifier WHITE_TEXTURE = Identifier.withDefaultNamespace("textures/misc/white.png");

    private static volatile boolean checked;
    private static volatile Object irisApi;
    private static volatile Method isShaderPackInUse;

    private static final Function<Identifier, RenderType> SHADER_ADDITIVE = Util.memoize(texture ->
            RenderType.create(
                    "hpslib_vfx_shader_additive",
                    RenderSetup.builder(RenderPipelines.EYES)
                            .withTexture("Sampler0", texture)
                            .useLightmap()
                            .useOverlay()
                            .setOutputTarget(OutputTarget.ITEM_ENTITY_TARGET)
                            .sortOnUpload()
                            .bufferSize(16384)
                            .createRenderSetup()
            )
    );

    private static final Function<Identifier, RenderType> SHADER_TRANSLUCENT = Util.memoize(texture ->
            RenderType.create(
                    "hpslib_vfx_shader_translucent",
                    RenderSetup.builder(RenderPipelines.ENTITY_TRANSLUCENT_EMISSIVE)
                            .withTexture("Sampler0", texture)
                            .useLightmap()
                            .useOverlay()
                            .setOutputTarget(OutputTarget.ITEM_ENTITY_TARGET)
                            .sortOnUpload()
                            .bufferSize(16384)
                            .createRenderSetup()
            )
    );

    private static final Function<Identifier, RenderType> SHADER_SOLID = Util.memoize(texture ->
            RenderType.create(
                    "hpslib_vfx_shader_solid",
                    RenderSetup.builder(RenderPipelines.ENTITY_SOLID)
                            .withTexture("Sampler0", texture)
                            .useLightmap()
                            .useOverlay()
                            .setOutputTarget(OutputTarget.ITEM_ENTITY_TARGET)
                            .bufferSize(16384)
                            .createRenderSetup()
            )
    );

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

    // 光影安全的带贴图双面加法发光管线。
    public static RenderType additiveGlow(Identifier texture) {
        return SHADER_ADDITIVE.apply(Objects.requireNonNull(texture, "texture"));
    }

    // 光影安全的带贴图双面半透明发光管线。
    public static RenderType translucentEmissive(Identifier texture) {
        return SHADER_TRANSLUCENT.apply(Objects.requireNonNull(texture, "texture"));
    }

    // 光影安全的带贴图双面不透明发光管线（写入深度）。
    public static RenderType solid(Identifier texture) {
        return SHADER_SOLID.apply(Objects.requireNonNull(texture, "texture"));
    }
}
