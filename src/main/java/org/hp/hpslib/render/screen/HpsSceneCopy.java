package org.hp.hpslib.render.screen;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

// 全模组共享的单帧主帧缓冲颜色快照（1.21.1 NeoForge）：
// 供屏幕畸变、黑洞折射、热浪与后处理着色器按需复用，避免多个模组重复分配全分辨率 FBO 并在同一帧内重复拷贝主缓冲。
public final class HpsSceneCopy {
    private static TextureTarget target;
    private static boolean ready;

    private HpsSceneCopy() {
    }

    // 捕获当前主帧缓冲颜色内容（窗口尺寸变化时自动重建，若本帧已就绪且无需强制重抓可先检查 isReady）。
    public static void capture() {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (main == null || main.width <= 0 || main.height <= 0) {
            return;
        }
        if (target == null) {
            target = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
        } else if (target.width != main.width || target.height != main.height) {
            target.resize(main.width, main.height, Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
        }
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.frameBufferId);
        GlStateManager._glBlitFrameBuffer(
                0, 0, main.width, main.height,
                0, 0, target.width, target.height,
                GL11.GL_COLOR_BUFFER_BIT,
                GL11.GL_NEAREST
        );
        main.bindWrite(false);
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

    // 返回当前快照的 OpenGL 颜色纹理 ID（调用前需确保已 capture）。
    public static int textureId() {
        return target != null ? target.getColorTextureId() : 0;
    }

    // 释放底层 FBO 显存（在登出或资源重置时自动调用）。
    public static void release() {
        ready = false;
        if (target != null) {
            target.destroyBuffers();
            target = null;
        }
    }
}
