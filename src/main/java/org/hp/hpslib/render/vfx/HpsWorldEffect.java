package org.hp.hpslib.render.vfx;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

// 客户端定时世界 3D 特效接口：
// 交给 HpsWorldVfx 统一托管生命周期（暂停冻结、切世界自动清理、上限保护与跨版本渲染阶段挂载），无需各模组重复编写事件样板。
public interface HpsWorldEffect {
    // 每客户端刻推进一次，返回 false 时自动从队列移除。
    boolean tick(ClientLevel level);

    // 在世界渲染阶段输出几何顶点（RenderContext 已完成相机相对坐标平移）。
    void render(HpsWorldVfx.RenderContext context);

    // 当全局特效数量达到上限时是否允许被优先淘汰（攻击预警、关键落点提示建议返回 false）。
    default boolean isDisposable() {
        return true;
    }

    // 淘汰排序参考优先级（数值越高越晚被淘汰，默认 0）。
    default int priority() {
        return 0;
    }

    // 返回用于视距裁剪的世界坐标锚点，返回 null 表示不做视距裁剪。
    default @Nullable Vec3 anchorPos() {
        return null;
    }

    // 返回该特效的最大渲染可见距离（方块），超过后自动跳过绘制。
    default double maxRenderDistance() {
        return 128.0D;
    }
}
