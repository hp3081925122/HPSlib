package org.hp.hpslib.render.bossbar;

import net.minecraft.util.Mth;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// 自定义 Boss 血条动画状态追踪器：
// 按 BossEvent UUID 自动追踪掉血延迟残影（支持线性追赶与指数平滑收缩）、受击闪白与转阶段闪光，并自动清理过期条目。
public final class BossBarGaugeTracker {
    private static final float STALE_TIMEOUT_TICKS = 200.0F;

    private final float chipHoldTicks;
    private final float linearChipSpeed;
    private final float exponentialDecay;
    private final float hurtFlashTicks;
    private final float phaseFlashTicks;
    private final boolean useExponential;
    private final Map<UUID, Entry> states = new HashMap<>();

    // 不可变单帧血条动效采样结果。
    public record Sample(
            float progress,
            float ghostProgress,
            boolean holdingGhost,
            float hurtFlash,
            float phaseFlash,
            int phase
    ) {
    }

    private static final class Entry {
        float ghostProgress;
        float lastProgress;
        float holdUntilTime;
        float lastSampleTime;
        float lastHurtTime;
        float lastPhaseTime;
        int lastPhase;

        Entry(float progress, float time, int phase) {
            this.ghostProgress = progress;
            this.lastProgress = progress;
            this.holdUntilTime = time;
            this.lastSampleTime = time;
            this.lastHurtTime = -1000.0F;
            this.lastPhaseTime = -1000.0F;
            this.lastPhase = phase;
        }
    }

    // 创建线性追赶型掉血残影追踪器（停顿 holdTicks 拍后以每拍 speed 匀速追赶）。
    public static BossBarGaugeTracker linear(float holdTicks, float speedPerTick, float hurtFlashTicks, float phaseFlashTicks) {
        return new BossBarGaugeTracker(holdTicks, speedPerTick, 0.88F, hurtFlashTicks, phaseFlashTicks, false);
    }

    // 创建默认线性追赶型追踪器（停顿 10 拍、每拍 1.2%、受击闪白 4 拍、转阶段闪光 18 拍）。
    public static BossBarGaugeTracker defaultLinear() {
        return linear(10.0F, 0.012F, 4.0F, 18.0F);
    }

    // 创建指数平滑收缩型掉血残影追踪器（停顿 holdTicks 拍后每拍按 decay 比例贴近当前血量）。
    public static BossBarGaugeTracker exponential(float holdTicks, float decayPerTick, float hurtFlashTicks, float phaseFlashTicks) {
        return new BossBarGaugeTracker(holdTicks, 0.012F, decayPerTick, hurtFlashTicks, phaseFlashTicks, true);
    }

    private BossBarGaugeTracker(
            float chipHoldTicks,
            float linearChipSpeed,
            float exponentialDecay,
            float hurtFlashTicks,
            float phaseFlashTicks,
            boolean useExponential
    ) {
        this.chipHoldTicks = Math.max(0.0F, chipHoldTicks);
        this.linearChipSpeed = Math.max(1.0E-4F, linearChipSpeed);
        this.exponentialDecay = Mth.clamp(exponentialDecay, 0.1F, 0.99F);
        this.hurtFlashTicks = Math.max(0.5F, hurtFlashTicks);
        this.phaseFlashTicks = Math.max(0.5F, phaseFlashTicks);
        this.useExponential = useExponential;
    }

    // 推进并返回指定 Boss 血条在当前渲染时刻的残影与闪光采样值。
    public Sample sample(UUID bossBarId, float rawProgress, float renderTimeTicks, int currentPhase) {
        float progress = Mth.clamp(rawProgress, 0.0F, 1.0F);
        this.states.values().removeIf(entry -> renderTimeTicks - entry.lastSampleTime > STALE_TIMEOUT_TICKS || renderTimeTicks < entry.lastSampleTime);

        Entry entry = this.states.computeIfAbsent(bossBarId, id -> new Entry(progress, renderTimeTicks, currentPhase));
        if (currentPhase > entry.lastPhase) {
            entry.ghostProgress = progress;
            entry.lastPhaseTime = renderTimeTicks;
        }
        entry.lastPhase = currentPhase;

        if (progress < entry.lastProgress - 1.0E-4F) {
            entry.holdUntilTime = renderTimeTicks + this.chipHoldTicks;
            entry.lastHurtTime = renderTimeTicks;
        }

        if (progress >= entry.ghostProgress) {
            entry.ghostProgress = progress;
        } else if (renderTimeTicks > entry.holdUntilTime) {
            float dt = Math.max(0.0F, renderTimeTicks - Math.max(entry.lastSampleTime, entry.holdUntilTime));
            if (this.useExponential) {
                double steps = Math.min(5.0D, dt);
                entry.ghostProgress -= (float) ((entry.ghostProgress - progress) * (1.0D - Math.pow(this.exponentialDecay, steps)));
                if (entry.ghostProgress - progress < 0.002F) {
                    entry.ghostProgress = progress;
                }
            } else {
                entry.ghostProgress = Math.max(progress, entry.ghostProgress - dt * this.linearChipSpeed);
            }
        }

        entry.lastProgress = progress;
        entry.lastSampleTime = renderTimeTicks;

        float hurtFlash = 1.0F - Mth.clamp((renderTimeTicks - entry.lastHurtTime) / this.hurtFlashTicks, 0.0F, 1.0F);
        float phaseFlash = 1.0F - Mth.clamp((renderTimeTicks - entry.lastPhaseTime) / this.phaseFlashTicks, 0.0F, 1.0F);
        boolean holding = renderTimeTicks < entry.holdUntilTime;
        return new Sample(progress, entry.ghostProgress, holding, hurtFlash, phaseFlash, currentPhase);
    }

    // 清空所有追踪记录（切世界或登出时调用）。
    public void clear() {
        this.states.clear();
    }
}
