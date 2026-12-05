package org.hp.hpslib.camera;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;
import org.hp.hpslib.Hpslib;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// 全局统一客户端镜头震动引擎（1.20.1 Forge）：
// 汇总所有接入模组的瞬时冲击（trauma）与持续震源，统一做平方根能量融合、距离衰减、上限封顶与暂停冻结，
// 并通过 config/hpslib/camera.toml 提供一键开关、全局强度倍率与各轴最大角度热重载配置。
@Mod.EventBusSubscriber(modid = Hpslib.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HpsCameraShake {
    private static final float TRAUMA_DECAY_PER_TICK = 0.84F;
    private static final float MIN_ACTIVE_THRESHOLD = 0.001F;
    private static final int MAX_ACTIVE_PULSES = 16;
    private static final long CONFIG_RELOAD_INTERVAL_MS = 500L;

    private static final String DEFAULT_CONFIG_CONTENT = """
            # HPSlib 全局镜头震动配置 / HPSlib global camera shake configuration
            # 修改保存后约 0.5 秒自动生效，无需重启游戏 / Changes apply automatically within ~0.5s without restarting

            # 是否启用屏幕震动总开关（设为 false 可一键关闭所有接入 HPSlib 模组的镜头晃动）
            # Master toggle for camera shake (set to false to disable shake from all HPSlib-powered mods)
            enabled=true

            # 全局屏震强度倍率（范围 0.0 ~ 2.0，默认 1.0；晕 3D 玩家可调低或设为 0.0）
            # Global camera shake intensity multiplier (range 0.0 ~ 2.0, default 1.0)
            intensity=1.0

            # 单次偏移的偏航/俯仰/翻滚最大角度上限（角度值，防止多个 Boss 同屏触发震动时叠加失控）
            # Maximum yaw / pitch / roll offset caps in degrees (prevents excessive stacking when multiple bosses act together)
            max_yaw_degrees=2.4
            max_pitch_degrees=1.8
            # 将 max_roll_degrees 设为 0.0 可单独关闭容易导致晕眩的画面倾斜晃动
            # Set max_roll_degrees to 0.0 to disable screen tilt/roll while keeping subtle yaw/pitch recoil
            max_roll_degrees=1.5
            """;

    private static final Object LOCK = new Object();
    private static final List<TimedPulse> PULSES = new ArrayList<>();

    private static float trauma;
    private static float prevTrauma;
    private static long elapsedTicks;
    private static double phaseSeed;
    private static ClientLevel lastLevel;

    private static volatile CachedConfig cachedConfig;
    private static volatile long lastConfigCheckMillis;

    private HpsCameraShake() {
    }

    // 不可变全局屏震配置快照。
    public record ShakeConfig(
            boolean enabled,
            float intensity,
            float maxYawDegrees,
            float maxPitchDegrees,
            float maxRollDegrees
    ) {
        public static ShakeConfig defaults() {
            return new ShakeConfig(true, 1.0F, 2.4F, 1.8F, 1.5F);
        }
    }

    private static final class TimedPulse {
        final float strength;
        final int duration;
        int remaining;

        TimedPulse(float strength, int duration) {
            this.strength = strength;
            this.duration = duration;
            this.remaining = duration;
        }

        float amplitude(float partialTick) {
            float t = Mth.clamp((remaining - partialTick) / duration, 0.0F, 1.0F);
            return strength * t * t;
        }
    }

    private record CachedConfig(ShakeConfig config, long lastModifiedMillis, long fileSize) {
    }

    // ==================== 公开触发与查询接口（仅客户端调用） ====================

    // 叠加瞬时冲击量（trauma 模型，推荐范围 0.05 ~ 1.0，多模组并发叠加自动封顶 1.0）。
    public static void addTrauma(float amount) {
        if (!Float.isFinite(amount) || amount <= 0.0F) {
            return;
        }
        ShakeConfig cfg = config();
        if (!cfg.enabled() || cfg.intensity() <= 0.0001F) {
            return;
        }
        synchronized (LOCK) {
            if (trauma <= MIN_ACTIVE_THRESHOLD && PULSES.isEmpty()) {
                refreshPhaseSeed();
            }
            trauma = Mth.clamp(trauma + amount, 0.0F, 1.0F);
            if (prevTrauma < trauma) {
                prevTrauma = trauma;
            }
        }
    }

    // 按震源与当前客户端玩家的距离线性衰减后叠加瞬时冲击量（超出 radius 不触发）。
    public static void shakeAt(Vec3 origin, double radius, float amount) {
        if (origin == null) {
            return;
        }
        shakeAt(origin.x, origin.y, origin.z, radius, amount);
    }

    // 按三维坐标与当前客户端玩家的距离线性衰减后叠加瞬时冲击量。
    public static void shakeAt(double x, double y, double z, double radius, float amount) {
        if (!Float.isFinite(amount) || amount <= 0.0F || !Double.isFinite(radius) || radius <= 0.0D) {
            return;
        }
        double scale = playerDistanceFalloff(x, y, z, radius);
        if (scale > 0.0D) {
            addTrauma((float) (amount * scale));
        }
    }

    // 添加持续时间型震源（按二次曲线随剩余刻数平滑衰减，适合地震、蓄力与持续光束）。
    public static void shake(float strength, int durationTicks) {
        if (!Float.isFinite(strength) || strength <= 0.0F || durationTicks <= 0) {
            return;
        }
        ShakeConfig cfg = config();
        if (!cfg.enabled() || cfg.intensity() <= 0.0001F) {
            return;
        }
        float clampedStrength = Mth.clamp(strength, 0.0F, 1.5F);
        synchronized (LOCK) {
            if (trauma <= MIN_ACTIVE_THRESHOLD && PULSES.isEmpty()) {
                refreshPhaseSeed();
            }
            if (PULSES.size() >= MAX_ACTIVE_PULSES) {
                replaceWeakestPulse(clampedStrength, durationTicks);
            } else {
                PULSES.add(new TimedPulse(clampedStrength, durationTicks));
            }
        }
    }

    // 按震源与当前客户端玩家的距离线性衰减后添加持续时间型震源。
    public static void shakeAt(Vec3 origin, double radius, float strength, int durationTicks) {
        if (origin == null) {
            return;
        }
        shakeAt(origin.x, origin.y, origin.z, radius, strength, durationTicks);
    }

    // 按三维坐标与当前客户端玩家的距离线性衰减后添加持续时间型震源。
    public static void shakeAt(double x, double y, double z, double radius, float strength, int durationTicks) {
        if (!Float.isFinite(strength) || strength <= 0.0F || durationTicks <= 0 || !Double.isFinite(radius) || radius <= 0.0D) {
            return;
        }
        double scale = playerDistanceFalloff(x, y, z, radius);
        if (scale > 0.0D) {
            shake((float) (strength * scale), durationTicks);
        }
    }

    // 计算标准线性距离衰减系数，超出半径返回 0.0，零距离返回 1.0。
    public static double distanceFalloff(double distance, double radius) {
        if (!Double.isFinite(distance) || !Double.isFinite(radius) || radius <= 0.0D || distance >= radius) {
            return 0.0D;
        }
        if (distance <= 0.0D) {
            return 1.0D;
        }
        return 1.0D - distance / radius;
    }

    // 查询当前是否存在活跃震动。
    public static boolean isShaking() {
        synchronized (LOCK) {
            return trauma > MIN_ACTIVE_THRESHOLD || !PULSES.isEmpty();
        }
    }

    // 计算当前子刻经融合、封顶并乘以全局强度倍率后的有效震幅（范围 0.0 ~ 2.0）。
    public static float currentAmplitude(float partialTick) {
        float raw = computeRawAmplitude(partialTick);
        if (raw <= MIN_ACTIVE_THRESHOLD) {
            return 0.0F;
        }
        ShakeConfig cfg = config();
        if (!cfg.enabled() || cfg.intensity() <= 0.0001F) {
            return 0.0F;
        }
        return Math.min(1.0F, raw) * cfg.intensity();
    }

    // 立即清空所有震动状态（切世界、登出时自动调用，也可供过场动画跳过手动复位）。
    public static void clear() {
        synchronized (LOCK) {
            trauma = 0.0F;
            prevTrauma = 0.0F;
            PULSES.clear();
        }
    }

    // 返回全局屏震配置文件路径：config/hpslib/camera.toml。
    public static Path getConfigFile() {
        return FMLPaths.CONFIGDIR.get().resolve(Hpslib.MOD_ID).resolve("camera.toml");
    }

    // 读取并按需热重载全局屏震配置（首次调用时自动生成默认配置文件）。
    public static ShakeConfig config() {
        long now = System.currentTimeMillis();
        CachedConfig cached = cachedConfig;
        if (cached != null && now - lastConfigCheckMillis < CONFIG_RELOAD_INTERVAL_MS) {
            return cached.config();
        }
        lastConfigCheckMillis = now;
        try {
            Path configFile = getConfigFile();
            if (!Files.exists(configFile)) {
                ensureDefaultConfigFile(configFile);
            }
            long mtime = Files.exists(configFile) ? Files.getLastModifiedTime(configFile).toMillis() : -1L;
            long size = Files.exists(configFile) ? Files.size(configFile) : -1L;
            if (cached != null && cached.lastModifiedMillis() == mtime && cached.fileSize() == size) {
                return cached.config();
            }
            ShakeConfig parsed = parseConfig(configFile);
            cachedConfig = new CachedConfig(parsed, mtime, size);
            return parsed;
        } catch (Exception e) {
            Hpslib.LOGGER.warn("Failed to read HPSlib camera shake config, falling back to defaults: {}", e.getMessage());
            ShakeConfig fallback = ShakeConfig.defaults();
            cachedConfig = new CachedConfig(fallback, -1L, -1L);
            return fallback;
        }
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
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        tickStep();
    }

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.level == null || mc.player == null) {
            return;
        }
        float partialTick = (float) event.getPartialTick();
        float raw;
        double time;
        synchronized (LOCK) {
            if (trauma <= MIN_ACTIVE_THRESHOLD && PULSES.isEmpty()) {
                return;
            }
            raw = computeRawAmplitudeLocked(partialTick);
            time = (elapsedTicks + partialTick) + phaseSeed;
        }
        if (raw <= MIN_ACTIVE_THRESHOLD) {
            return;
        }
        ShakeConfig cfg = config();
        if (!cfg.enabled() || cfg.intensity() <= 0.0001F) {
            return;
        }
        float scaled = Math.min(1.0F, raw) * cfg.intensity();
        float waveYaw = (float) (0.65D * Math.sin(time * 2.71D) + 0.35D * Math.sin(time * 5.17D + 1.3D));
        float wavePitch = (float) (0.65D * Math.cos(time * 3.13D + 0.7D) + 0.35D * Math.sin(time * 6.07D + 2.4D));
        float waveRoll = (float) (0.65D * Math.sin(time * 2.19D + 1.9D) + 0.35D * Math.cos(time * 4.61D + 0.4D));

        event.setYaw(event.getYaw() + waveYaw * scaled * cfg.maxYawDegrees());
        event.setPitch(event.getPitch() + wavePitch * scaled * cfg.maxPitchDegrees());
        event.setRoll(event.getRoll() + waveRoll * scaled * cfg.maxRollDegrees());
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        lastLevel = null;
        clear();
    }

    // ==================== 内部步进与配置解析 ====================

    static void tickStep() {
        synchronized (LOCK) {
            if (trauma <= MIN_ACTIVE_THRESHOLD && PULSES.isEmpty()) {
                return;
            }
            elapsedTicks++;
            prevTrauma = trauma;
            trauma *= TRAUMA_DECAY_PER_TICK;
            if (trauma <= MIN_ACTIVE_THRESHOLD) {
                trauma = 0.0F;
                prevTrauma = 0.0F;
            }
            Iterator<TimedPulse> it = PULSES.iterator();
            while (it.hasNext()) {
                TimedPulse pulse = it.next();
                pulse.remaining--;
                if (pulse.remaining <= 0) {
                    it.remove();
                }
            }
        }
    }

    private static float computeRawAmplitude(float partialTick) {
        synchronized (LOCK) {
            return computeRawAmplitudeLocked(partialTick);
        }
    }

    private static float computeRawAmplitudeLocked(float partialTick) {
        float clampedPt = Mth.clamp(partialTick, 0.0F, 1.0F);
        float interpTrauma = Mth.lerp(clampedPt, prevTrauma, trauma);
        float traumaAmp = interpTrauma * interpTrauma;
        double sumSq = (double) traumaAmp * traumaAmp;
        for (int i = 0; i < PULSES.size(); i++) {
            float pulseAmp = PULSES.get(i).amplitude(clampedPt);
            sumSq += (double) pulseAmp * pulseAmp;
        }
        return sumSq <= 0.0D ? 0.0F : (float) Math.sqrt(sumSq);
    }

    private static void replaceWeakestPulse(float strength, int durationTicks) {
        int weakestIndex = -1;
        float weakestAmp = Float.MAX_VALUE;
        for (int i = 0; i < PULSES.size(); i++) {
            float amp = PULSES.get(i).amplitude(0.0F);
            if (amp < weakestAmp) {
                weakestAmp = amp;
                weakestIndex = i;
            }
        }
        if (weakestIndex >= 0 && strength >= weakestAmp) {
            PULSES.set(weakestIndex, new TimedPulse(strength, durationTicks));
        }
    }

    private static void refreshPhaseSeed() {
        phaseSeed = (System.nanoTime() & 0xFFFFL) * 0.01D;
    }

    private static double playerDistanceFalloff(double x, double y, double z, double radius) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return 0.0D;
        }
        double distSq = mc.player.distanceToSqr(x, y, z);
        if (distSq >= radius * radius) {
            return 0.0D;
        }
        return distanceFalloff(Math.sqrt(distSq), radius);
    }

    private static void ensureDefaultConfigFile(Path configFile) {
        try {
            Path parent = configFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(configFile, DEFAULT_CONFIG_CONTENT, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (Exception ignored) {
        }
    }

    private static ShakeConfig parseConfig(Path configFile) {
        ShakeConfig defaults = ShakeConfig.defaults();
        if (!Files.exists(configFile)) {
            return defaults;
        }
        Map<String, String> values = new HashMap<>();
        try {
            List<String> lines = Files.readAllLines(configFile, StandardCharsets.UTF_8);
            for (String rawLine : lines) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                    continue;
                }
                int eq = line.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String key = line.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                String val = stripInlineComment(line.substring(eq + 1).trim());
                values.put(key, val);
            }
        } catch (Exception e) {
            Hpslib.LOGGER.warn("Failed to parse HPSlib camera shake config: {}", e.getMessage());
            return defaults;
        }
        boolean enabled = parseBoolean(values.get("enabled"), defaults.enabled());
        float intensity = parseFloat(values.get("intensity"), defaults.intensity(), 0.0F, 2.0F);
        float maxYaw = parseFloat(values.get("max_yaw_degrees"), defaults.maxYawDegrees(), 0.0F, 15.0F);
        float maxPitch = parseFloat(values.get("max_pitch_degrees"), defaults.maxPitchDegrees(), 0.0F, 15.0F);
        float maxRoll = parseFloat(values.get("max_roll_degrees"), defaults.maxRollDegrees(), 0.0F, 15.0F);
        return new ShakeConfig(enabled, intensity, maxYaw, maxPitch, maxRoll);
    }

    private static String stripInlineComment(String raw) {
        String s = raw;
        if (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))) {
            return s.substring(1, s.length() - 1).trim();
        }
        int hash = s.indexOf('#');
        if (hash >= 0) {
            s = s.substring(0, hash).trim();
        }
        return s;
    }

    private static boolean parseBoolean(String raw, boolean fallback) {
        if (raw == null || raw.isEmpty()) {
            return fallback;
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "true", "1", "yes", "on" -> true;
            case "false", "0", "no", "off" -> false;
            default -> fallback;
        };
    }

    private static float parseFloat(String raw, float fallback, float min, float max) {
        if (raw == null || raw.isEmpty()) {
            return fallback;
        }
        try {
            float parsed = Float.parseFloat(raw);
            if (!Float.isFinite(parsed)) {
                return fallback;
            }
            return Mth.clamp(parsed, min, max);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
