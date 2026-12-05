package org.hp.hpslib.render;

import mezz.jei.common.Internal;
import mezz.jei.common.gui.elements.DrawableNineSliceTexture;
import mezz.jei.common.gui.textures.Textures;
import mezz.jei.common.util.ImmutableRect2i;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

// 统一封装 JEI 原生滚动条纹理获取与绘制，屏蔽不同版本 JEI 内部绘制类变更。
public final class JeiScrollbarAssets {
    public static final int SCROLLBAR_WIDTH = 14;
    public static final int SCROLLBAR_EXTRA_WIDTH = 16;
    public static final int MIN_MARKER_HEIGHT = 14;

    private JeiScrollbarAssets() {
    }

    // 绘制 JEI 原生滚动条背景轨道，若运行环境异常则自动回退到标准灰框。
    public static void drawScrollbarTrack(GuiGraphics guiGraphics, int x, int y, int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        try {
            Textures textures = Internal.getTextures();
            DrawableNineSliceTexture background = textures.getScrollbarBackground();
            background.draw(guiGraphics, new ImmutableRect2i(x, y, width, height));
            return;
        } catch (LinkageError | RuntimeException ignored) {
            // JEI 未就绪或内部纹理方法变化时降级绘制，避免崩溃。
        }
        guiGraphics.fill(x, y, x + width, y + height, 0xFF8B8B8B);
        guiGraphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, 0xFFB5B5B5);
    }

    // 绘制 JEI 原生滚动条滑块，若运行环境异常则自动回退到标准滑块样式。
    public static void drawScrollbarThumb(GuiGraphics guiGraphics, int x, int y, int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        try {
            Textures textures = Internal.getTextures();
            DrawableNineSliceTexture marker = textures.getScrollbarMarker();
            marker.draw(guiGraphics, new ImmutableRect2i(x, y, width, height));
            return;
        } catch (LinkageError | RuntimeException ignored) {
            // JEI 未就绪或内部纹理方法变化时降级绘制，避免崩溃。
        }
        guiGraphics.fill(x, y, x + width, y + height, 0xFF555555);
        guiGraphics.fill(x, y, x + width - 1, y + height - 1, 0xFFE0E0E0);
        guiGraphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, 0xFFC6C6C6);
    }

    // 根据轨道高度、可视高度和内容总高度计算滑块像素高度。
    public static int computeThumbHeight(int trackHeight, int visibleHeight, int contentHeight) {
        int innerTrackHeight = Math.max(0, trackHeight - 2);
        if (innerTrackHeight == 0) {
            return 0;
        }
        if (contentHeight <= visibleHeight || contentHeight <= 0) {
            return innerTrackHeight;
        }
        int calculated = Math.round(innerTrackHeight * (visibleHeight / (float) contentHeight));
        return Mth.clamp(calculated, Math.min(MIN_MARKER_HEIGHT, innerTrackHeight), innerTrackHeight);
    }

    // 根据滚动比例（0.0 到 1.0）计算滑块顶部 Y 坐标。
    public static int computeThumbY(int trackY, int trackHeight, int thumbHeight, float scrollRatio) {
        int totalSpace = Math.max(0, trackHeight - 2 - thumbHeight);
        return trackY + 1 + Math.round(totalSpace * Mth.clamp(scrollRatio, 0.0F, 1.0F));
    }
}
