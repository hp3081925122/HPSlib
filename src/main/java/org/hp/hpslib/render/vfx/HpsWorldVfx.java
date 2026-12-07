package org.hp.hpslib.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.hp.hpslib.Hpslib;
import org.hp.hpslib.config.HpsHotConfig;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

// 全局客户端世界 3D 特效生命周期调度器（1.20.1 Forge，纯客户端、不含网络通道）：
// 统一管理 ACTIVE/PENDING 双队列、暂停冻结、切世界/登出清理、按优先级与可丢弃标记执行上限淘汰，
// 并自动挂载 RenderLevelStageEvent 与提供跨版本一致的 RenderContext#submit 提交接口。
@Mod.EventBusSubscriber(modid = Hpslib.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HpsWorldVfx {
    private static final String DEFAULT_CONFIG_CONTENT = """
            # HPSlib 全局客户端世界特效调度配置 / HPSlib global world VFX scheduler configuration
            # 修改保存后约 0.5 秒自动生效，无需重启游戏 / Changes apply automatically within ~0.5s without restarting

            # 是否启用由 HPSlib 托管的世界 3D 特效（设为 false 可在低配机器上整体关闭）
            # Master toggle for HPSlib-managed world 3D VFX
            enabled=true

            # 同时存活的托管世界特效最大数量（范围 32 ~ 2048，默认 384；超限时优先保留预警类关键特效）
            # Maximum concurrent managed world VFX instances (range 32 ~ 2048, default 384)
            max_effects=384

            # 特效渲染可见距离倍率（范围 0.25 ~ 2.0，默认 1.0）
            # Render distance multiplier for managed world VFX (range 0.25 ~ 2.0, default 1.0)
            render_distance_scale=1.0
            """;

    private static final Object LOCK = new Object();
    private static final List<HpsWorldEffect> ACTIVE = new ArrayList<>();
    private static final List<HpsWorldEffect> PENDING = new ArrayList<>();
    private static boolean ticking;
    private static ClientLevel lastLevel;
    private static volatile HpsHotConfig<VfxConfig> hotConfig;

    private HpsWorldVfx() {
    }

    // 不可变世界特效调度配置快照。
    public record VfxConfig(boolean enabled, int maxEffects, float renderDistanceScale) {
        public static VfxConfig defaults() {
            return new VfxConfig(true, 384, 1.0F);
        }
    }

    // 跨版本世界特效渲染上下文：已完成相机相对坐标平移，推荐统一通过 submit(renderType, drawer) 绘制以兼容 1.20.1~26.3。
    public static final class RenderContext {
        private final ClientLevel level;
        private final PoseStack poseStack;
        private final Camera camera;
        private final Vec3 cameraPos;
        private final Quaternionf cameraRotation;
        private final Vector3f cameraLeft;
        private final Vector3f cameraUp;
        private final float partialTick;
        private final MultiBufferSource.BufferSource bufferSource;
        private final Set<RenderType> usedRenderTypes = new LinkedHashSet<>();

        RenderContext(
                ClientLevel level,
                PoseStack poseStack,
                Camera camera,
                float partialTick,
                MultiBufferSource.BufferSource bufferSource
        ) {
            this.level = level;
            this.poseStack = poseStack;
            this.camera = camera;
            this.cameraPos = camera.getPosition();
            this.cameraRotation = new Quaternionf(camera.rotation());
            this.cameraLeft = new Vector3f(camera.getLeftVector());
            this.cameraUp = new Vector3f(camera.getUpVector());
            this.partialTick = partialTick;
            this.bufferSource = bufferSource;
        }

        public ClientLevel level() {
            return this.level;
        }

        public PoseStack poseStack() {
            return this.poseStack;
        }

        public Camera camera() {
            return this.camera;
        }

        public Vec3 cameraPos() {
            return this.cameraPos;
        }

        public Quaternionf cameraRotation() {
            return this.cameraRotation;
        }

        public Vector3f cameraLeft() {
            return this.cameraLeft;
        }

        public Vector3f cameraUp() {
            return this.cameraUp;
        }

        public float partialTick() {
            return this.partialTick;
        }

        public MultiBufferSource.BufferSource bufferSource() {
            return this.bufferSource;
        }

        // 跨版本统一提交自定义几何绘制（1.20.1/1.21.1/26.1.2 写入 BufferSource 并自动统一 flush，26.2+ 委托 SubmitNodeCollector）。
        public void submit(RenderType renderType, BiConsumer<PoseStack.Pose, VertexConsumer> drawer) {
            Objects.requireNonNull(renderType, "renderType");
            Objects.requireNonNull(drawer, "drawer");
            this.usedRenderTypes.add(renderType);
            VertexConsumer consumer = this.bufferSource.getBuffer(renderType);
            drawer.accept(this.poseStack.last(), consumer);
        }

        void flush() {
            for (RenderType type : this.usedRenderTypes) {
                this.bufferSource.endBatch(type);
            }
            this.usedRenderTypes.clear();
        }
    }

    // ==================== 公开操作与配置接口 ====================

    // 向全局调度器添加一个客户端世界特效实例（线程安全，在 tick 期间调用会自动入队 PENDING）。
    public static void add(HpsWorldEffect effect) {
        if (effect == null) {
            return;
        }
        VfxConfig cfg = config();
        if (!cfg.enabled()) {
            return;
        }
        synchronized (LOCK) {
            if (ticking) {
                PENDING.add(effect);
                return;
            }
            ACTIVE.add(effect);
            enforceCapLocked(cfg.maxEffects());
        }
    }

    // 查询当前活跃世界特效数量。
    public static int activeCount() {
        synchronized (LOCK) {
            return ACTIVE.size() + PENDING.size();
        }
    }

    // 立即清空所有托管世界特效。
    public static void clear() {
        synchronized (LOCK) {
            ACTIVE.clear();
            PENDING.clear();
        }
    }

    // 返回世界特效调度配置文件路径：config/hpslib/vfx.toml。
    public static Path getConfigFile() {
        return HpsHotConfig.hpslibFile("vfx.toml");
    }

    // 读取并按需热重载世界特效调度配置。
    public static VfxConfig config() {
        return hotConfig().get();
    }

    // ==================== 客户端事件监听 ====================

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            lastLevel = null;
            clear();
            return;
        }
        if (level != lastLevel) {
            lastLevel = level;
            clear();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        VfxConfig cfg = config();
        if (!cfg.enabled()) {
            clear();
            return;
        }
        synchronized (LOCK) {
            if (!PENDING.isEmpty()) {
                ACTIVE.addAll(PENDING);
                PENDING.clear();
            }
            ticking = true;
            try {
                ACTIVE.removeIf(effect -> !safeTick(effect, level));
            } finally {
                ticking = false;
            }
            if (!PENDING.isEmpty()) {
                ACTIVE.addAll(PENDING);
                PENDING.clear();
            }
            enforceCapLocked(cfg.maxEffects());
        }
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        VfxConfig cfg = config();
        if (!cfg.enabled()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        List<HpsWorldEffect> snapshot;
        synchronized (LOCK) {
            if (ACTIVE.isEmpty()) {
                return;
            }
            snapshot = new ArrayList<>(ACTIVE);
        }
        Camera camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        float partialTick = event.getPartialTick();
        double distScale = cfg.renderDistanceScale();

        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
        RenderContext ctx = new RenderContext(level, poseStack, camera, partialTick, bufferSource);
        try {
            for (HpsWorldEffect effect : snapshot) {
                Vec3 anchor = effect.anchorPos();
                if (anchor != null) {
                    double maxDist = effect.maxRenderDistance() * distScale;
                    if (camPos.distanceToSqr(anchor) > maxDist * maxDist) {
                        continue;
                    }
                }
                try {
                    effect.render(ctx);
                } catch (Throwable t) {
                    Hpslib.LOGGER.warn("HpsWorldVfx effect render error ({}): {}", effect.getClass().getSimpleName(), t.getMessage());
                }
            }
            ctx.flush();
        } finally {
            poseStack.popPose();
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        lastLevel = null;
        clear();
    }

    // ==================== 内部辅助 ====================

    private static boolean safeTick(HpsWorldEffect effect, ClientLevel level) {
        try {
            return effect.tick(level);
        } catch (Throwable t) {
            Hpslib.LOGGER.warn("HpsWorldVfx effect tick error ({}): {}", effect.getClass().getSimpleName(), t.getMessage());
            return false;
        }
    }

    private static void enforceCapLocked(int maxEffects) {
        while (ACTIVE.size() > maxEffects) {
            int victimIndex = -1;
            int lowestPriority = Integer.MAX_VALUE;
            for (int i = 0; i < ACTIVE.size(); i++) {
                HpsWorldEffect candidate = ACTIVE.get(i);
                if (!candidate.isDisposable()) {
                    continue;
                }
                int prio = candidate.priority();
                if (prio < lowestPriority) {
                    lowestPriority = prio;
                    victimIndex = i;
                }
            }
            if (victimIndex < 0) {
                // 全是不可丢弃特效时，仅在超限 2 倍保护阈值以上才按队首淘汰，避免死循环内存增长。
                if (ACTIVE.size() > maxEffects * 2) {
                    ACTIVE.remove(0);
                    continue;
                }
                break;
            }
            ACTIVE.remove(victimIndex);
        }
    }

    private static HpsHotConfig<VfxConfig> hotConfig() {
        HpsHotConfig<VfxConfig> existing = hotConfig;
        if (existing != null) {
            return existing;
        }
        synchronized (HpsWorldVfx.class) {
            if (hotConfig == null) {
                hotConfig = new HpsHotConfig<>(
                        getConfigFile(),
                        DEFAULT_CONFIG_CONTENT,
                        VfxConfig::defaults,
                        HpsWorldVfx::parseConfig
                );
            }
            return hotConfig;
        }
    }

    private static VfxConfig parseConfig(Map<String, String> values) {
        VfxConfig defaults = VfxConfig.defaults();
        boolean enabled = HpsHotConfig.parseBoolean(values.get("enabled"), defaults.enabled());
        int maxEffects = HpsHotConfig.parseInt(values.get("max_effects"), defaults.maxEffects(), 32, 2048);
        float distScale = HpsHotConfig.parseFloat(values.get("render_distance_scale"), defaults.renderDistanceScale(), 0.25F, 2.0F);
        return new VfxConfig(enabled, maxEffects, distScale);
    }
}
