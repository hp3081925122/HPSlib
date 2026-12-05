package org.hp.hpslib.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;

// 通过缓存反射读取可选 KubeJS 玩家的独立持久化数据，未安装 KubeJS 时返回 null。
public final class KubeJSPersistentDataBridge {
    private static final String WITH_PERSISTENT_DATA = "dev.latvian.mods.kubejs.core.WithPersistentData";
    private static volatile boolean checked;
    private static volatile Method getter;

    private KubeJSPersistentDataBridge() {
    }

    @Nullable
    public static CompoundTag get(@Nullable Player player) {
        if (!checked) {
            synchronized (KubeJSPersistentDataBridge.class) {
                if (!checked) {
                    try {
                        getter = Class.forName(WITH_PERSISTENT_DATA).getMethod("kjs$getPersistentData");
                    } catch (ReflectiveOperationException | LinkageError ignored) {
                        getter = null;
                    }
                    checked = true;
                }
            }
        }

        Method method = getter;
        if (method == null || player == null) {
            return null;
        }

        try {
            Object data = method.invoke(player);
            return data instanceof CompoundTag tag ? tag : null;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }
}
