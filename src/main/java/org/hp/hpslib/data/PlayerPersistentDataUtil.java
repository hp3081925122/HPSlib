package org.hp.hpslib.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

// 统一封装实体与玩家持久化 NBT 读写、可选 KubeJS persistentData 回退以及一次性标记写入（不含网络通道）。
public final class PlayerPersistentDataUtil {
    private PlayerPersistentDataUtil() {
    }

    // 读取实体原生的 NeoForge 持久化数据标签。
    @Nullable
    public static CompoundTag getNativePersistentData(@Nullable Entity entity) {
        return entity == null ? null : entity.getPersistentData();
    }

    // 读取可选 KubeJS 挂在玩家上的独立持久化数据标签。
    @Nullable
    public static CompoundTag getKubeJSPersistentData(@Nullable Player player) {
        return KubeJSPersistentDataBridge.get(player);
    }

    // 按原生持久化数据优先、KubeJS 持久化数据兜底的顺序读取指定键。
    @Nullable
    public static Tag getTag(@Nullable Player player, @Nullable String key) {
        if (player == null || key == null || key.isEmpty()) {
            return null;
        }
        CompoundTag nativeData = player.getPersistentData();
        Tag value = nativeData.get(key);
        if (value != null) {
            return value;
        }
        CompoundTag kubejsData = KubeJSPersistentDataBridge.get(player);
        return kubejsData == null ? null : kubejsData.get(key);
    }

    // 检查玩家持久化数据中是否存在指定键（同时检查原生与可选 KubeJS）。
    public static boolean hasTag(@Nullable Player player, @Nullable String key) {
        return getTag(player, key) != null;
    }

    // 读取字符串值，键缺失时返回回退值。
    public static String getString(@Nullable Player player, @Nullable String key, String fallback) {
        Tag value = getTag(player, key);
        return value == null ? fallback : value.asString().orElse(fallback);
    }

    // 查询实体原生持久化数据中的一次性布尔标记是否已设置。
    public static boolean isFlagSet(@Nullable Entity entity, @Nullable String flagKey) {
        if (entity == null || flagKey == null || flagKey.isEmpty()) {
            return false;
        }
        return entity.getPersistentData().getBooleanOr(flagKey, false);
    }

    // 仅在首次调用时向实体原生持久化数据写入标记并返回 true，后续加载重复调用返回 false（适用于一次性属性初始化）。
    public static boolean markAppliedOnce(@Nullable Entity entity, @Nullable String flagKey) {
        if (entity == null || flagKey == null || flagKey.isEmpty()) {
            return false;
        }
        CompoundTag data = entity.getPersistentData();
        if (data.getBooleanOr(flagKey, false)) {
            return false;
        }
        data.putBoolean(flagKey, true);
        return true;
    }
}
