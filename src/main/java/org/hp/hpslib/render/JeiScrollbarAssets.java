package org.hp.hpslib.render;

import mezz.jei.api.gui.drawable.IScalableDrawable;
import mezz.jei.common.Internal;
import mezz.jei.common.gui.textures.Textures;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.hp.hpslib.Hpslib;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;

// 统一封装滚动条纹理获取与绘制：支持 JEI 原生材质（自动跟随 JEI 材质包）、资源包可替换九宫格贴图与自定义 ARGB 颜色。
public final class JeiScrollbarAssets {
    public static final int SCROLLBAR_WIDTH = 14;
    public static final int SCROLLBAR_EXTRA_WIDTH = 16;
    public static final int MIN_MARKER_HEIGHT = 14;

    private static final Identifier BUILTIN_TRACK_TEXTURE =
            Identifier.fromNamespaceAndPath(Hpslib.MOD_ID, "textures/gui/scrollbar_track.png");
    private static final Identifier BUILTIN_THUMB_TEXTURE =
            Identifier.fromNamespaceAndPath(Hpslib.MOD_ID, "textures/gui/scrollbar_thumb.png");

    private static volatile boolean textureMethodsResolved;
    private static volatile Method scrollbarBackgroundGetter;
    private static volatile Method scrollbarMarkerGetter;

    private JeiScrollbarAssets() {
    }

    // 使用全局外观主题绘制滚动条背景轨道（向后兼容旧签名）。
    public static void drawScrollbarTrack(GuiGraphicsExtractor guiGraphics, int x, int y, int width, int height) {
        drawScrollbarTrack(guiGraphics, x, y, width, height, HpslibUiTheme.current());
    }

    // 使用指定外观主题绘制滚动条背景轨道。
    public static void drawScrollbarTrack(
            GuiGraphicsExtractor guiGraphics,
            int x,
            int y,
            int width,
            int height,
            @Nullable HpslibUiTheme.PanelTheme theme
    ) {
        if (width <= 0 || height <= 0) {
            return;
        }
        HpslibUiTheme.PanelTheme resolved = theme != null ? theme : HpslibUiTheme.current();
        if (resolved.scrollbarMode() == HpslibUiTheme.ScrollbarMode.COLOR) {
            drawColoredTrack(guiGraphics, x, y, width, height, resolved.scrollbarTrackColor());
            return;
        }
        if (resolved.scrollbarMode() == HpslibUiTheme.ScrollbarMode.AUTO) {
            IScalableDrawable background = resolveScrollbarDrawable(false);
            if (background != null) {
                background.draw(guiGraphics, x, y, width, height);
                return;
            }
        }
        if (PanelRenderer.drawConfiguredTexture(
                guiGraphics,
                resolved.scrollbarTrackTexture(),
                resolved.localTextureDirectory(),
                x,
                y,
                width,
                height,
                14,
                14,
                2,
                BUILTIN_TRACK_TEXTURE
        )) {
            return;
        }
        drawColoredTrack(guiGraphics, x, y, width, height, resolved.scrollbarTrackColor());
    }

    // 使用全局外观主题绘制滚动条滑块（向后兼容旧签名）。
    public static void drawScrollbarThumb(GuiGraphicsExtractor guiGraphics, int x, int y, int width, int height) {
        drawScrollbarThumb(guiGraphics, x, y, width, height, HpslibUiTheme.current());
    }

    // 使用指定外观主题绘制滚动条滑块。
    public static void drawScrollbarThumb(
            GuiGraphicsExtractor guiGraphics,
            int x,
            int y,
            int width,
            int height,
            @Nullable HpslibUiTheme.PanelTheme theme
    ) {
        if (width <= 0 || height <= 0) {
            return;
        }
        HpslibUiTheme.PanelTheme resolved = theme != null ? theme : HpslibUiTheme.current();
        if (resolved.scrollbarMode() == HpslibUiTheme.ScrollbarMode.COLOR) {
            drawColoredThumb(guiGraphics, x, y, width, height, resolved.scrollbarThumbColor(), resolved.scrollbarThumbBorderColor());
            return;
        }
        if (resolved.scrollbarMode() == HpslibUiTheme.ScrollbarMode.AUTO) {
            IScalableDrawable marker = resolveScrollbarDrawable(true);
            if (marker != null) {
                marker.draw(guiGraphics, x, y, width, height);
                return;
            }
        }
        if (PanelRenderer.drawConfiguredTexture(
                guiGraphics,
                resolved.scrollbarThumbTexture(),
                resolved.localTextureDirectory(),
                x,
                y,
                width,
                height,
                12,
                14,
                2,
                BUILTIN_THUMB_TEXTURE
        )) {
            return;
        }
        drawColoredThumb(guiGraphics, x, y, width, height, resolved.scrollbarThumbColor(), resolved.scrollbarThumbBorderColor());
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

    private static void drawColoredTrack(GuiGraphicsExtractor guiGraphics, int x, int y, int width, int height, int trackColor) {
        if ((trackColor >>> 24) == 0) {
            return;
        }
        PanelRenderer.drawColoredPanel(guiGraphics, x, y, width, height, trackColor, 0x55000000, 0x38FFFFFF);
    }

    private static void drawColoredThumb(GuiGraphicsExtractor guiGraphics, int x, int y, int width, int height, int thumbColor, int borderColor) {
        if ((thumbColor >>> 24) == 0 && (borderColor >>> 24) == 0) {
            return;
        }
        PanelRenderer.drawColoredPanel(guiGraphics, x, y, width, height, thumbColor, borderColor, 0x60000000);
    }

    // 一次性缓存 Textures 上的滚动条获取方法，避免直接绑定内部返回值类型。
    private static IScalableDrawable resolveScrollbarDrawable(boolean marker) {
        try {
            Textures textures = Internal.getTextures();
            if (textures == null) {
                return null;
            }
            if (!textureMethodsResolved) {
                scrollbarBackgroundGetter = textures.getClass().getMethod("getScrollbarBackground");
                scrollbarMarkerGetter = textures.getClass().getMethod("getScrollbarMarker");
                textureMethodsResolved = true;
            }
            Method getter = marker ? scrollbarMarkerGetter : scrollbarBackgroundGetter;
            if (getter == null) {
                return null;
            }
            Object result = getter.invoke(textures);
            if (result instanceof IScalableDrawable scalable) {
                return scalable;
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            // JEI 未就绪或内部纹理方法变化时降级绘制，避免崩溃。
        }
        return null;
    }
}
