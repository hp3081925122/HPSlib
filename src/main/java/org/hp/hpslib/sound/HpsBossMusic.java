package org.hp.hpslib.sound;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.hp.hpslib.Hpslib;
import org.hp.hpslib.config.HpsHotConfig;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;

// 全局零 Mixin 客户端 Boss 战斗音乐仲裁器（1.20.1 Forge）：
// 汇总所有接入模组的 Boss 音乐播放请求，按「优先级最高 -> 距离最近」唯一裁决胜出曲目，自动压制原版 MusicManager 背景音乐，
// 并负责平滑淡入/淡出、切歌无缝过渡、脱战宽限、切世界清理以及 config/hpslib/music.toml 热重载全局音量/总开关配置。
@Mod.EventBusSubscriber(modid = Hpslib.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HpsBossMusic {
    private static final int REQUEST_TTL_TICKS = 10;
    private static final int STOP_VANILLA_INTERVAL_TICKS = 10;

    private static final String DEFAULT_CONFIG_CONTENT = """
            # HPSlib 全局 Boss 战斗音乐配置 / HPSlib global boss music configuration
            # 修改保存后约 0.5 秒自动生效，无需重启游戏 / Changes apply automatically within ~0.5s without restarting

            # 是否启用由 HPSlib 统一仲裁的 Boss 战斗音乐
            # Master toggle for HPSlib-managed boss battle music
            enabled=true

            # 全局 Boss 音乐音量倍率（范围 0.0 ~ 2.0，默认 1.0；与原版音乐滑块相乘）
            # Global boss music volume multiplier (range 0.0 ~ 2.0, default 1.0)
            volume=1.0

            # 音乐淡入与淡出过渡刻数（范围 5 ~ 120，默认 30 刻约 1.5 秒）
            # Fade-in and fade-out duration in ticks (range 5 ~ 120, default 30 ticks)
            fade_ticks=30
            """;

    private static final Object LOCK = new Object();
    private static final Map<Object, ActiveRequest> REQUESTS = new HashMap<>();

    private static @Nullable TrackSoundInstance activeTrack;
    private static @Nullable SoundEvent activeSoundEvent;
    private static int ticksSinceVanillaSuppress;
    private static ClientLevel lastLevel;
    private static volatile HpsHotConfig<MusicConfig> hotConfig;

    private HpsBossMusic() {
    }

    // 不可变全局音乐配置快照。
    public record MusicConfig(boolean enabled, float volume, int fadeTicks) {
        public static MusicConfig defaults() {
            return new MusicConfig(true, 1.0F, 30);
        }
    }

    private static final class ActiveRequest {
        final SoundEvent sound;
        final int priority;
        final double distanceSq;
        final boolean looping;
        int ttl;

        ActiveRequest(SoundEvent sound, int priority, double distanceSq, boolean looping, int ttl) {
            this.sound = sound;
            this.priority = priority;
            this.distanceSq = distanceSq;
            this.looping = looping;
            this.ttl = ttl;
        }
    }

    private static final class TrackSoundInstance extends AbstractTickableSoundInstance {
        private final SoundEvent soundEvent;
        private float fadeProgress;
        private boolean fadingOut;
        private int fadeTicks;
        private float volumeMultiplier;

        TrackSoundInstance(SoundEvent sound, boolean looping, int fadeTicks, float volumeMultiplier) {
            super(sound, SoundSource.MUSIC, SoundInstance.createUnseededRandom());
            this.soundEvent = sound;
            this.attenuation = Attenuation.NONE;
            this.relative = true;
            this.looping = looping;
            this.delay = 0;
            this.fadeTicks = Math.max(1, fadeTicks);
            this.volumeMultiplier = volumeMultiplier;
            this.fadeProgress = 0.02F;
            this.volume = 0.02F * volumeMultiplier;
            this.pitch = 1.0F;
        }

        @Override
        public boolean canPlaySound() {
            return true;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        void updateTarget(boolean shouldFadeOut, int fadeTicks, float volumeMultiplier) {
            this.fadingOut = shouldFadeOut;
            this.fadeTicks = Math.max(1, fadeTicks);
            this.volumeMultiplier = volumeMultiplier;
        }

        void forceStop() {
            this.stop();
        }

        @Override
        public void tick() {
            float step = 1.0F / this.fadeTicks;
            if (this.fadingOut) {
                this.fadeProgress = Math.max(0.0F, this.fadeProgress - step);
                if (this.fadeProgress <= 0.005F) {
                    this.volume = 0.0F;
                    this.stop();
                    return;
                }
            } else {
                this.fadeProgress = Math.min(1.0F, this.fadeProgress + step);
            }
            this.volume = Math.max(0.001F, this.fadeProgress * this.volumeMultiplier);
        }
    }

    // ==================== 公开请求与控制接口（仅客户端调用） ====================

    // 为存活且处于 maxRange 范围内的 Boss 实体续期战斗音乐请求（推荐在实体 client tick 或客户端事件中每刻调用）。
    public static void request(@Nullable Entity boss, @Nullable SoundEvent sound, int priority, double maxRange) {
        if (boss == null || sound == null || !boss.isAlive() || boss.isRemoved() || boss.isSilent()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || boss.level() != mc.level) {
            return;
        }
        double distSq = boss.distanceToSqr(mc.player);
        if (maxRange > 0.0D && distSq > maxRange * maxRange) {
            return;
        }
        request(boss.getUUID(), sound, priority, distSq, true);
    }

    // 通过自定义来源键续期一次音乐播放请求（自动在 REQUEST_TTL_TICKS 刻未续期后平滑淡出）。
    public static void request(Object sourceKey, @Nullable SoundEvent sound, int priority, double distanceSq, boolean looping) {
        if (sourceKey == null || sound == null) {
            return;
        }
        synchronized (LOCK) {
            REQUESTS.put(sourceKey, new ActiveRequest(sound, priority, Math.max(0.0D, distanceSq), looping, REQUEST_TTL_TICKS));
        }
    }

    // 主动撤销指定 Boss 实体的音乐请求（例如 Boss 死亡瞬间立刻触发淡出，无需等待 TTL 过期）。
    public static void release(@Nullable Entity boss) {
        if (boss != null) {
            release(boss.getUUID());
        }
    }

    // 主动撤销指定来源键的音乐请求。
    public static void release(@Nullable Object sourceKey) {
        if (sourceKey == null) {
            return;
        }
        synchronized (LOCK) {
            REQUESTS.remove(sourceKey);
        }
    }

    // 立即停止所有由 HPSlib 托管的 Boss 音乐并清空请求表。
    public static void stopAll() {
        TrackSoundInstance toStop;
        synchronized (LOCK) {
            REQUESTS.clear();
            toStop = activeTrack;
            activeTrack = null;
            activeSoundEvent = null;
        }
        if (toStop != null) {
            toStop.forceStop();
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.getSoundManager() != null) {
                mc.getSoundManager().stop(toStop);
            }
        }
    }

    // 查询当前是否正在播放托管的 Boss 音乐。
    public static boolean isPlaying() {
        synchronized (LOCK) {
            return activeTrack != null && !activeTrack.isStopped();
        }
    }

    // 返回 Boss 音乐配置文件路径：config/hpslib/music.toml。
    public static Path getConfigFile() {
        return HpsHotConfig.hpslibFile("music.toml");
    }

    // 读取并按需热重载 Boss 音乐配置。
    public static MusicConfig config() {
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
            stopAll();
            return;
        }
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            stopAll();
            return;
        }
        if (mc.isPaused()) {
            return;
        }

        MusicConfig cfg = config();
        float mcMusicVol = mc.options.getSoundSourceVolume(SoundSource.MUSIC);
        if (!cfg.enabled() || cfg.volume() <= 0.001F || mcMusicVol <= 0.001F) {
            if (isPlaying()) {
                stopAll();
            } else {
                synchronized (LOCK) {
                    REQUESTS.clear();
                }
            }
            return;
        }

        ActiveRequest winner = null;
        synchronized (LOCK) {
            Iterator<ActiveRequest> it = REQUESTS.values().iterator();
            while (it.hasNext()) {
                ActiveRequest req = it.next();
                if (req.ttl <= 0) {
                    it.remove();
                    continue;
                }
                req.ttl--;
                if (winner == null || req.priority > winner.priority
                        || (req.priority == winner.priority && req.distanceSq < winner.distanceSq)) {
                    winner = req;
                }
            }

            if (activeTrack != null && activeTrack.isStopped()) {
                activeTrack = null;
                activeSoundEvent = null;
            }

            if (winner == null) {
                if (activeTrack != null) {
                    activeTrack.updateTarget(true, cfg.fadeTicks(), cfg.volume());
                }
                return;
            }

            if (activeTrack != null && Objects.equals(activeSoundEvent, winner.sound)) {
                activeTrack.updateTarget(false, cfg.fadeTicks(), cfg.volume());
            } else if (activeTrack != null) {
                // 目标曲目切换时先快速淡出旧曲目，旧曲目停播后下一刻立刻淡入新曲目，避免两首 BGM 同时重叠。
                activeTrack.updateTarget(true, Math.max(5, cfg.fadeTicks() / 2), cfg.volume());
            } else {
                TrackSoundInstance created = new TrackSoundInstance(winner.sound, winner.looping, cfg.fadeTicks(), cfg.volume());
                activeTrack = created;
                activeSoundEvent = winner.sound;
                mc.getMusicManager().stopPlaying();
                mc.getSoundManager().play(created);
                ticksSinceVanillaSuppress = 0;
            }
        }

        // 在托管 Boss 音乐播放期间定期压制原版随机背景音乐，防止双轨叠加。
        ticksSinceVanillaSuppress++;
        if (ticksSinceVanillaSuppress >= STOP_VANILLA_INTERVAL_TICKS) {
            ticksSinceVanillaSuppress = 0;
            mc.getMusicManager().stopPlaying();
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        lastLevel = null;
        stopAll();
    }

    private static HpsHotConfig<MusicConfig> hotConfig() {
        HpsHotConfig<MusicConfig> existing = hotConfig;
        if (existing != null) {
            return existing;
        }
        synchronized (HpsBossMusic.class) {
            if (hotConfig == null) {
                hotConfig = new HpsHotConfig<>(
                        getConfigFile(),
                        DEFAULT_CONFIG_CONTENT,
                        MusicConfig::defaults,
                        HpsBossMusic::parseConfig
                );
            }
            return hotConfig;
        }
    }

    private static MusicConfig parseConfig(Map<String, String> values) {
        MusicConfig defaults = MusicConfig.defaults();
        boolean enabled = HpsHotConfig.parseBoolean(values.get("enabled"), defaults.enabled());
        float volume = HpsHotConfig.parseFloat(values.get("volume"), defaults.volume(), 0.0F, 2.0F);
        int fadeTicks = HpsHotConfig.parseInt(values.get("fade_ticks"), defaults.fadeTicks(), 5, 120);
        return new MusicConfig(enabled, volume, fadeTicks);
    }
}
