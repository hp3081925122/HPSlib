package org.hp.hpslib.render.bossbar;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.hp.hpslib.Hpslib;
import org.hp.hpslib.config.HpsHotConfig;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

// 跨版本自定义 Boss 血条统一注册与分发中心（1.20.1 Forge）：
// 屏蔽各版本 BossEventProgress 事件、时间采样与 GuiGraphics 差异，并通过 config/hpslib/bossbar.toml 允许玩家一键切回原版样式。
@Mod.EventBusSubscriber(modid = Hpslib.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HpsBossBar {
    private static final String DEFAULT_CONFIG_CONTENT = """
            # HPSlib 自定义 Boss 血条全局配置 / HPSlib custom boss bar global configuration
            # 修改保存后约 0.5 秒自动生效，无需重启游戏 / Changes apply automatically within ~0.5s without restarting

            # 是否启用由 HPSlib 接管的自定义 Boss 血条样式（设为 false 可一键全部回退为原版血条）
            # Master toggle for HPSlib-managed custom boss bars (set to false to restore vanilla boss bars)
            enabled=true
            """;

    private static final List<Registration> REGISTRATIONS = new CopyOnWriteArrayList<>();
    private static final BossBarGaugeTracker SHARED_TRACKER = BossBarGaugeTracker.defaultLinear();
    private static ClientLevel lastLevel;
    private static volatile HpsHotConfig<BossBarConfig> hotConfig;

    private HpsBossBar() {
    }

    // 不可变自定义血条配置快照。
    public record BossBarConfig(boolean enabled) {
        public static BossBarConfig defaults() {
            return new BossBarConfig(true);
        }
    }

    // 血条渲染回调接口：返回 true 表示已接管并取消原版血条绘制，返回 false 表示保留原版（仅在原版基础上追加附加条，例如多部件副血条）。
    @FunctionalInterface
    public interface BossBarRenderer {
        boolean render(Context context);
    }

    // 单条 Boss 血条渲染上下文。
    public static final class Context {
        private final CustomizeGuiOverlayEvent.BossEventProgress event;
        private final HpsBossBarCanvas canvas;
        private final ClientLevel level;
        private final float renderTimeTicks;
        private final float partialTick;

        Context(
                CustomizeGuiOverlayEvent.BossEventProgress event,
                HpsBossBarCanvas canvas,
                ClientLevel level,
                float renderTimeTicks,
                float partialTick
        ) {
            this.event = event;
            this.canvas = canvas;
            this.level = level;
            this.renderTimeTicks = renderTimeTicks;
            this.partialTick = partialTick;
        }

        public LerpingBossEvent bossEvent() {
            return this.event.getBossEvent();
        }

        public HpsBossBarCanvas canvas() {
            return this.canvas;
        }

        public ClientLevel level() {
            return this.level;
        }

        public int x() {
            return this.event.getX();
        }

        public int y() {
            return this.event.getY();
        }

        public int increment() {
            return this.event.getIncrement();
        }

        public void setIncrement(int increment) {
            this.event.setIncrement(increment);
        }

        public float renderTimeTicks() {
            return this.renderTimeTicks;
        }

        public float partialTick() {
            return this.partialTick;
        }

        // 使用共享默认线性掉血残影追踪器采样当前血条状态。
        public BossBarGaugeTracker.Sample sampleSharedGauge(int phase) {
            return SHARED_TRACKER.sample(this.event.getBossEvent().getId(), this.event.getBossEvent().getProgress(), this.renderTimeTicks, phase);
        }
    }

    private record Registration(String id, int priority, Predicate<LerpingBossEvent> matcher, BossBarRenderer renderer) {
    }

    // ==================== 公开注册与配置接口 ====================

    // 按 Boss 血条标题的翻译键注册自定义血条渲染器（同键重复注册时覆盖旧条目）。
    public static void registerByTranslationKey(String translationKey, BossBarRenderer renderer) {
        Objects.requireNonNull(translationKey, "translationKey");
        registerByMatcher(
                "key:" + translationKey,
                boss -> boss.getName().getContents() instanceof TranslatableContents tc && translationKey.equals(tc.getKey()),
                renderer,
                0
        );
    }

    // 按自定义条件与优先级注册 Boss 血条渲染器（priority 越大越先匹配）。
    public static void registerByMatcher(
            String registrationId,
            Predicate<LerpingBossEvent> matcher,
            BossBarRenderer renderer,
            int priority
    ) {
        Objects.requireNonNull(registrationId, "registrationId");
        Objects.requireNonNull(matcher, "matcher");
        Objects.requireNonNull(renderer, "renderer");
        REGISTRATIONS.removeIf(r -> r.id().equals(registrationId));
        REGISTRATIONS.add(new Registration(registrationId, priority, matcher, renderer));
        REGISTRATIONS.sort(Comparator.comparingInt(Registration::priority).reversed());
    }

    // 取消指定注册 ID 对应的自定义血条渲染器。
    public static void unregister(String registrationId) {
        if (registrationId == null) {
            return;
        }
        REGISTRATIONS.removeIf(r -> r.id().equals(registrationId));
    }

    // 获取共享默认掉血残影追踪器。
    public static BossBarGaugeTracker sharedTracker() {
        return SHARED_TRACKER;
    }

    // 返回自定义 Boss 血条配置文件路径：config/hpslib/bossbar.toml。
    public static Path getConfigFile() {
        return HpsHotConfig.hpslibFile("bossbar.toml");
    }

    // 读取并按需热重载自定义 Boss 血条配置。
    public static BossBarConfig config() {
        return hotConfig().get();
    }

    // ==================== 客户端事件监听 ====================

    @SubscribeEvent
    public static void onBossBarProgress(CustomizeGuiOverlayEvent.BossEventProgress event) {
        if (REGISTRATIONS.isEmpty() || !config().enabled()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        if (level != lastLevel) {
            lastLevel = level;
            SHARED_TRACKER.clear();
        }
        LerpingBossEvent boss = event.getBossEvent();
        for (Registration reg : REGISTRATIONS) {
            if (!reg.matcher().test(boss)) {
                continue;
            }
            float partialTick = mc.getFrameTime();
            float renderTime = level.getGameTime() + partialTick;
            Context ctx = new Context(event, new HpsBossBarCanvas(event.getGuiGraphics()), level, renderTime, partialTick);
            boolean replaced = reg.renderer().render(ctx);
            if (replaced) {
                event.setCanceled(true);
            }
            return;
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        lastLevel = null;
        SHARED_TRACKER.clear();
    }

    private static HpsHotConfig<BossBarConfig> hotConfig() {
        HpsHotConfig<BossBarConfig> existing = hotConfig;
        if (existing != null) {
            return existing;
        }
        synchronized (HpsBossBar.class) {
            if (hotConfig == null) {
                hotConfig = new HpsHotConfig<>(
                        getConfigFile(),
                        DEFAULT_CONFIG_CONTENT,
                        BossBarConfig::defaults,
                        values -> new BossBarConfig(HpsHotConfig.parseBoolean(values.get("enabled"), true))
                );
            }
            return hotConfig;
        }
    }
}
