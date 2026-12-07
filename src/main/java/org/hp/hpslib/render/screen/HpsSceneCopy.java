package org.hp.hpslib.render.screen;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

// 全模组共享的单帧主帧缓冲颜色快照（26.2 NeoForge）：
// 供屏幕畸变、黑洞折射、热浪与后处理着色器按需复用，避免多个模组重复分配全分辨率离屏纹理并在同一帧内重复拷贝主缓冲。
public final class HpsSceneCopy {
    private static TextureTarget target;
    private static boolean ready;

    private HpsSceneCopy() {
    }

    // 捕获当前主帧缓冲颜色内容（窗口尺寸变化时自动重建，兼容 RenderSystem.outputColorTextureOverride）。
    public static void capture() {
        RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        if (main == null) {
            return;
        }
        GpuTexture source = RenderSystem.outputColorTextureOverride != null
                ? RenderSystem.outputColorTextureOverride.texture()
                : main.getColorTexture();
        if (source == null) {
            return;
        }
        int width = source.getWidth(0);
        int height = source.getHeight(0);
        if (width <= 0 || height <= 0) {
            return;
        }
        if (target == null) {
            target = new TextureTarget("hpslib_scene_copy", width, height, false, GpuFormat.RGBA8_UNORM);
        } else if (target.width != width || target.height != height) {
            target.resize(width, height);
        }
        GpuTexture dest = target.getColorTexture();
        if (dest == null) {
            return;
        }
        RenderSystem.getDevice().createCommandEncoder()
                .copyTextureToTexture(source, dest, 0, 0, 0, 0, 0, width, height);
        ready = true;
    }

    // 若当前帧尚未抓取则执行一次捕获，避免同帧内多个特效重复拷贝主缓冲。
    public static void captureIfNeeded() {
        if (!isReady()) {
            capture();
        }
    }

    // 查询当前帧缓冲快照是否已就绪。
    public static boolean isReady() {
        return ready && target != null;
    }

    // 标记当前帧快照失效（通常在后处理或本帧绘制结束后调用）。
    public static void invalidate() {
        ready = false;
    }

    // 返回当前快照的 GPU 颜色纹理视图（调用前需确保已 capture）。
    public static @Nullable GpuTextureView textureView() {
        return target != null ? target.getColorTextureView() : null;
    }

    // 释放底层离屏纹理显存（在登出或资源重置时自动调用）。
    public static void release() {
        ready = false;
        if (target != null) {
            target.destroyBuffers();
            target = null;
        }
    }
}
