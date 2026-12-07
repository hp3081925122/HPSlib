package org.hp.hpslib.render.screen;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.hp.hpslib.Hpslib;
import org.hp.hpslib.camera.HpsCameraShake;
import org.hp.hpslib.config.HpsHotConfig;
import org.hp.hpslib.media.DynamicTextureUtil;

import java.nio.file.Path;
import java.util.Map;

// 全局统一客户端屏幕叠加后效引擎（1.20.1 Forge）：
// 汇总所有接入模组的全屏闪光、边缘暗角、心跳脉冲与全屏染色，统一做上限封顶、暂停冻结与切世界清零，
// 并通过 config/hpslib/screen_fx.toml 提供光敏安全保护开关与最大亮度上限配置；内置程序化径向暗角纹理，零外部资产依赖。
@Mod.EventBusSubscriber(modid = Hpslib.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HpsScreenFx {
    private static final int VIGNETTE_TEX_SIZE = 128;
    private static final ResourceLocation VIGNETTE_TEX_ID = new ResourceLocation(Hpslib.MOD_ID, "dynamic/soft_vignette");
    private static final float MIN_ACTIVE_THRESHOLD = 0.004F;

    private static final String DEFAULT_CONFIG_CONTENT = """
            # HPSlib 全局屏幕后效配置 / HPSlib global screen FX configuration
            # 修改保存后约 0.5 秒自动生效，无需重启游戏 / Changes apply automatically within ~0.5s without restarting

            # 是否启用屏幕闪光、暗角与脉冲等全屏特效总开关
            # Master toggle for full-screen flash, vignette, and pulse effects
            enabled=true

            # 全局屏幕特效强度倍率（范围 0.0 ~ 1.5，默认 1.0）
            # Global screen FX intensity multiplier (range 0.0 ~ 1.5, default 1.0)
            intensity=1.0

            # 全屏闪光最大不透明度上限（范围 0.0 ~ 1.0，默认 0.75；光敏玩家可设为 0.0 或调低至 0.25）
            # Maximum full-screen flash opacity cap (range 0.0 ~ 1.0, default 0.75; set 0.0 for photosensitive safety)
            max_flash_alpha=0.75

            # 是否允许显示屏幕边缘暗角与心跳脉冲
            # Whether edge vignette and heartbeat pulse overlays are allowed
            allow_vignette=true
            allow_pulse=true
            """;

    private static final Object LOCK = new Object();

    private static float flash;
    private static float prevFlash;
    private static int flashRgb = 0xFFFFFF;

    private static float vignette;
    private static float prevVignette;
    private static float holdVignette;
    private static int vignetteRgb = 0x000000;

    private static float pulse;
    private static float prevPulse;
    private static int pulseRgb = 0x104060;

    private static float tint;
    private static float prevTint;
    private static float holdTint;
    private static int tintRgb = 0x000000;

    private static ClientLevel lastLevel;
    private static DynamicTexture vignetteTexture;
    private static volatile HpsHotConfig<ScreenFxConfig> hotConfig;

    private HpsScreenFx() {
    }

    // 不可变屏幕后效配置快照。
    public record ScreenFxConfig(
            boolean enabled,
            float intensity,
            float maxFlashAlpha,
            boolean allowVignette,
            boolean allowPulse
    ) {
        public static ScreenFxConfig defaults() {
            return new ScreenFxConfig(true, 1.0F, 0.75F, true, true);
        }
    }

    // ==================== 公开触发与控制接口（仅客户端调用） ====================

    // 触发一次瞬时全屏闪光（amount 推荐范围 0.1 ~ 1.0，rgb 为 0xRRGGBB）。
    public static void flash(float amount, int rgb) {
        if (!Float.isFinite(amount) || amount <= 0.0F) {
            return;
        }
        ScreenFxConfig cfg = config();
        if (!cfg.enabled() || cfg.intensity() <= 0.0001F || cfg.maxFlashAlpha() <= 0.0001F) {
            return;
        }
        float clamped = Mth.clamp(amount, 0.0F, 1.0F);
        synchronized (LOCK) {
            if (clamped >= flash) {
                flash = clamped;
                prevFlash = Math.max(prevFlash, clamped);
                flashRgb = rgb & 0x00FFFFFF;
            }
        }
    }

    // 按震源与当前客户端玩家的距离线性衰减后触发全屏闪光。
    public static void flashAt(Vec3 origin, double radius, float amount, int rgb) {
        if (origin == null || !Double.isFinite(radius) || radius <= 0.0D) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        double dist = Math.sqrt(mc.player.distanceToSqr(origin));
        double scale = HpsCameraShake.distanceFalloff(dist, radius);
        if (scale > 0.0D) {
            flash((float) (amount * scale), rgb);
        }
    }

    // 触发一次渐退型屏幕边缘暗角（适合重击、领域爆发与注视警告）。
    public static void vignette(float amount, int rgb) {
        if (!Float.isFinite(amount) || amount <= 0.0F) {
            return;
        }
        ScreenFxConfig cfg = config();
        if (!cfg.enabled() || !cfg.allowVignette() || cfg.intensity() <= 0.0001F) {
            return;
        }
        float clamped = Mth.clamp(amount, 0.0F, 1.0F);
        synchronized (LOCK) {
            if (clamped >= vignette) {
                vignette = clamped;
                vignetteRgb = rgb & 0x00FFFFFF;
            }
        }
    }

    // 持续维持边缘暗角（在领域或 Boss 蓄力期间每刻调用，停止调用后平滑淡出）。
    public static void sustainVignette(float amount, int rgb) {
        if (!Float.isFinite(amount) || amount <= 0.0F) {
            return;
        }
        ScreenFxConfig cfg = config();
        if (!cfg.enabled() || !cfg.allowVignette() || cfg.intensity() <= 0.0001F) {
            return;
        }
        float clamped = Mth.clamp(amount, 0.0F, 1.0F);
        synchronized (LOCK) {
            if (clamped >= holdVignette) {
                holdVignette = clamped;
                vignetteRgb = rgb & 0x00FFFFFF;
            }
        }
    }

    // 触发一次快速衰减的边缘心跳脉冲（可与暗角叠加，适合监守者心跳、狂暴预警）。
    public static void pulse(float amount, int rgb) {
        if (!Float.isFinite(amount) || amount <= 0.0F) {
            return;
        }
        ScreenFxConfig cfg = config();
        if (!cfg.enabled() || !cfg.allowPulse() || cfg.intensity() <= 0.0001F) {
            return;
        }
        float clamped = Mth.clamp(amount, 0.0F, 1.0F);
        synchronized (LOCK) {
            if (clamped >= pulse) {
                pulse = clamped;
                prevPulse = Math.max(prevPulse, clamped);
                pulseRgb = rgb & 0x00FFFFFF;
            }
        }
    }

    // 持续维持轻微全屏氛围染色（例如虚空压抑、灼热热浪或低血红幕，停止调用后平滑淡出）。
    public static void sustainTint(float amount, int rgb) {
        if (!Float.isFinite(amount) || amount <= 0.0F) {
            return;
        }
        ScreenFxConfig cfg = config();
        if (!cfg.enabled() || cfg.intensity() <= 0.0001F) {
            return;
        }
        float clamped = Mth.clamp(amount, 0.0F, 0.65F);
        synchronized (LOCK) {
            if (clamped >= holdTint) {
                holdTint = clamped;
                tintRgb = rgb & 0x00FFFFFF;
            }
        }
    }

    // 立即清空所有活跃的屏幕后效状态。
    public static void clear() {
        synchronized (LOCK) {
            flash = 0.0F;
            prevFlash = 0.0F;
            vignette = 0.0F;
            prevVignette = 0.0F;
            holdVignette = 0.0F;
            pulse = 0.0F;
            prevPulse = 0.0F;
            tint = 0.0F;
            prevTint = 0.0F;
            holdTint = 0.0F;
        }
    }

    // 返回全局屏幕后效配置文件路径：config/hpslib/screen_fx.toml。
    public static Path getConfigFile() {
        return HpsHotConfig.hpslibFile("screen_fx.toml");
    }

    // 读取并按需热重载全局屏幕后效配置。
    public static ScreenFxConfig config() {
        return hotConfig().get();
    }

    // ==================== 客户端事件监听 ====================

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            lastLevel = null;
            clear();
            return;
        }
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            clear();
            HpsSceneCopy.invalidate();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        synchronized (LOCK) {
            prevFlash = flash;
            prevVignette = vignette;
            prevPulse = pulse;
            prevTint = tint;

            flash = Math.max(0.0F, flash * 0.80F - 0.012F);
            if (flash < MIN_ACTIVE_THRESHOLD) {
                flash = 0.0F;
            }

            if (holdVignette > 0.0F) {
                vignette = Mth.lerp(0.25F, vignette, holdVignette);
            } else {
                vignette *= 0.88F;
            }
            if (vignette < MIN_ACTIVE_THRESHOLD) {
                vignette = 0.0F;
            }
            holdVignette = 0.0F;

            pulse = Math.max(0.0F, pulse * 0.82F - 0.015F);
            if (pulse < MIN_ACTIVE_THRESHOLD) {
                pulse = 0.0F;
            }

            if (holdTint > 0.0F) {
                tint = Mth.lerp(0.22F, tint, holdTint);
            } else {
                tint *= 0.88F;
            }
            if (tint < MIN_ACTIVE_THRESHOLD) {
                tint = 0.0F;
            }
            holdTint = 0.0F;
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        HpsSceneCopy.invalidate();
        ScreenFxConfig cfg = config();
        if (!cfg.enabled() || cfg.intensity() <= 0.0001F) {
            return;
        }
        float pt = Mth.clamp(event.getPartialTick(), 0.0F, 1.0F);
        float curFlash;
        int curFlashRgb;
        float curVignette;
        int curVignetteRgb;
        float curPulse;
        int curPulseRgb;
        float curTint;
        int curTintRgb;

        synchronized (LOCK) {
            curFlash = Mth.lerp(pt, prevFlash, flash);
            curFlashRgb = flashRgb;
            curVignette = Mth.lerp(pt, prevVignette, vignette);
            curVignetteRgb = vignetteRgb;
            curPulse = Mth.lerp(pt, prevPulse, pulse);
            curPulseRgb = pulseRgb;
            curTint = Mth.lerp(pt, prevTint, tint);
            curTintRgb = tintRgb;
        }

        if (curFlash < MIN_ACTIVE_THRESHOLD && curVignette < MIN_ACTIVE_THRESHOLD
                && curPulse < MIN_ACTIVE_THRESHOLD && curTint < MIN_ACTIVE_THRESHOLD) {
            return;
        }

        GuiGraphics graphics = event.getGuiGraphics();
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        float scale = cfg.intensity();

        // 1. 氛围全屏染色
        float tintAlpha = Mth.clamp(curTint * scale, 0.0F, 0.65F);
        if (tintAlpha >= MIN_ACTIVE_THRESHOLD) {
            int argb = (Math.round(tintAlpha * 255.0F) << 24) | curTintRgb;
            graphics.fill(0, 0, width, height, argb);
        }

        // 2. 柔边径向暗角
        if (cfg.allowVignette()) {
            float vigAlpha = Mth.clamp(curVignette * scale, 0.0F, 0.92F);
            if (vigAlpha >= MIN_ACTIVE_THRESHOLD) {
                drawVignette(graphics, width, height, curVignetteRgb, vigAlpha);
            }
        }

        // 3. 心跳边缘脉冲
        if (cfg.allowPulse()) {
            float pulseAlpha = Mth.clamp(curPulse * scale, 0.0F, 0.85F);
            if (pulseAlpha >= MIN_ACTIVE_THRESHOLD) {
                drawVignette(graphics, width, height, curPulseRgb, pulseAlpha);
            }
        }

        // 4. 全屏闪光（受 max_flash_alpha 光敏保护封顶）
        float flashAlpha = Mth.clamp(curFlash * scale, 0.0F, cfg.maxFlashAlpha());
        if (flashAlpha >= MIN_ACTIVE_THRESHOLD) {
            int argb = (Math.round(flashAlpha * 255.0F) << 24) | curFlashRgb;
            graphics.fill(0, 0, width, height, argb);
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        lastLevel = null;
        clear();
        HpsSceneCopy.release();
    }

    // ==================== 内部纹理与配置 ====================

    private static void drawVignette(GuiGraphics graphics, int width, int height, int rgb, float alpha) {
        ensureVignetteTexture();
        float r = ((rgb >>> 16) & 0xFF) / 255.0F;
        float g = ((rgb >>> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        graphics.setColor(r, g, b, alpha);
        graphics.blit(VIGNETTE_TEX_ID, 0, 0, width, height, 0.0F, 0.0F, VIGNETTE_TEX_SIZE, VIGNETTE_TEX_SIZE, VIGNETTE_TEX_SIZE, VIGNETTE_TEX_SIZE);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
    }

    private static void ensureVignetteTexture() {
        if (vignetteTexture != null) {
            return;
        }
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, VIGNETTE_TEX_SIZE, VIGNETTE_TEX_SIZE, false);
        float half = (VIGNETTE_TEX_SIZE - 1) * 0.5F;
        for (int y = 0; y < VIGNETTE_TEX_SIZE; y++) {
            float ny = (y - half) / half;
            for (int x = 0; x < VIGNETTE_TEX_SIZE; x++) {
                float nx = (x - half) / half;
                float dist = Mth.sqrt(nx * nx + ny * ny);
                float edge = Mth.clamp((dist - 0.52F) / 0.72F, 0.0F, 1.0F);
                float alpha = edge * edge * (3.0F - 2.0F * edge);
                int a = Mth.clamp(Math.round(alpha * 255.0F), 0, 255);
                DynamicTextureUtil.setPixelArgb(image, x, y, (a << 24) | 0x00FFFFFF);
            }
        }
        vignetteTexture = DynamicTextureUtil.createDynamicTexture("hpslib_soft_vignette", image, true);
        Minecraft.getInstance().getTextureManager().register(VIGNETTE_TEX_ID, vignetteTexture);
    }

    private static HpsHotConfig<ScreenFxConfig> hotConfig() {
        HpsHotConfig<ScreenFxConfig> existing = hotConfig;
        if (existing != null) {
            return existing;
        }
        synchronized (HpsScreenFx.class) {
            if (hotConfig == null) {
                hotConfig = new HpsHotConfig<>(
                        getConfigFile(),
                        DEFAULT_CONFIG_CONTENT,
                        ScreenFxConfig::defaults,
                        HpsScreenFx::parseConfig
                );
            }
            return hotConfig;
        }
    }

    private static ScreenFxConfig parseConfig(Map<String, String> values) {
        ScreenFxConfig defaults = ScreenFxConfig.defaults();
        boolean enabled = HpsHotConfig.parseBoolean(values.get("enabled"), defaults.enabled());
        float intensity = HpsHotConfig.parseFloat(values.get("intensity"), defaults.intensity(), 0.0F, 1.5F);
        float maxFlash = HpsHotConfig.parseFloat(values.get("max_flash_alpha"), defaults.maxFlashAlpha(), 0.0F, 1.0F);
        boolean allowVignette = HpsHotConfig.parseBoolean(values.get("allow_vignette"), defaults.allowVignette());
        boolean allowPulse = HpsHotConfig.parseBoolean(values.get("allow_pulse"), defaults.allowPulse());
        return new ScreenFxConfig(enabled, intensity, maxFlash, allowVignette, allowPulse);
    }
}
