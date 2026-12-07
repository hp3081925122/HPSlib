package org.hp.hpslib.render.bossbar;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

// 跨版本自定义 Boss 血条 2D 绘制画布（26.x NeoForge 实现）：
// 屏蔽 1.20.1/1.21.1 GuiGraphics 与 26.x GuiGraphicsExtractor + RenderPipelines.GUI_TEXTURED 的绘制签名差异，
// 并内置横向无缝循环平铺滚动条 tileHorizontal、缩放裁切绘制与居中标题。
public final class HpsBossBarCanvas {
    private final GuiGraphicsExtractor graphics;
    private final Font font;

    public HpsBossBarCanvas(GuiGraphicsExtractor graphics) {
        this.graphics = graphics;
        this.font = Minecraft.getInstance().font;
    }

    public GuiGraphicsExtractor raw() {
        return this.graphics;
    }

    public Font font() {
        return this.font;
    }

    public int guiWidth() {
        return this.graphics.guiWidth();
    }

    public int guiHeight() {
        return this.graphics.guiHeight();
    }

    // 26.x 由 GUI_TEXTURED 管线自动管理混合状态，保留对称签名以保持跨版本调用一致。
    public void beginBlend() {
    }

    // 26.x 由 GUI_TEXTURED 管线自动管理混合状态，保留对称签名以保持跨版本调用一致。
    public void endBlend() {
    }

    // 1:1 采样绘制指定区域贴图。
    public void blit(Identifier texture, int x, int y, float u, float v, int width, int height, int texWidth, int texHeight) {
        if (width <= 0 || height <= 0) {
            return;
        }
        this.graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, texWidth, texHeight);
    }

    // 支持源区域与目标尺寸独立缩放的贴图绘制（常用于高清血条边框与裁切填充条）。
    public void blitScaled(
            Identifier texture,
            int x,
            int y,
            int width,
            int height,
            float u,
            float v,
            int srcWidth,
            int srcHeight,
            int texWidth,
            int texHeight
    ) {
        if (width <= 0 || height <= 0 || srcWidth <= 0 || srcHeight <= 0) {
            return;
        }
        this.graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, srcWidth, srcHeight, texWidth, texHeight);
    }

    // 带 ARGB 染色的贴图绘制。
    public void blitTinted(
            Identifier texture,
            int x,
            int y,
            int width,
            int height,
            float u,
            float v,
            int srcWidth,
            int srcHeight,
            int texWidth,
            int texHeight,
            int argb
    ) {
        if (width <= 0 || height <= 0 || srcWidth <= 0 || srcHeight <= 0 || (argb >>> 24) == 0) {
            return;
        }
        this.graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, srcWidth, srcHeight, texWidth, texHeight, argb);
    }

    // 将宽为 tileWidth 的无缝循环条带从 scrollOffset 开始横向平铺填满指定 width（常用于流动能量血槽）。
    public void tileHorizontal(
            Identifier texture,
            int x,
            int y,
            float v,
            int width,
            int height,
            int tileWidth,
            int scrollOffset,
            int texWidth,
            int texHeight
    ) {
        if (width <= 0 || height <= 0 || tileWidth <= 0) {
            return;
        }
        int drawn = 0;
        while (drawn < width) {
            int u = Math.floorMod(scrollOffset + drawn, tileWidth);
            int chunk = Math.min(tileWidth - u, width - drawn);
            this.graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x + drawn, y, (float) u, v, chunk, height, texWidth, texHeight);
            drawn += chunk;
        }
    }

    // 绘制纯色/半透明填充矩形（ARGB 格式）。
    public void fill(int x0, int y0, int x1, int y1, int argb) {
        if (x1 <= x0 || y1 <= y0 || (argb >>> 24) == 0) {
            return;
        }
        this.graphics.fill(x0, y0, x1, y1, argb);
    }

    // 绘制带阴影的普通文本。
    public void drawText(Component text, int x, int y, int argb, boolean shadow) {
        this.graphics.text(this.font, text, x, y, argb, shadow);
    }

    // 以 centerX 为水平中心绘制带阴影的居中标题。
    public void drawCenteredText(Component text, int centerX, int y, int argb, boolean shadow) {
        int left = centerX - this.font.width(text) / 2;
        this.graphics.text(this.font, text, left, y, argb, shadow);
    }
}
