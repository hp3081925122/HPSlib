package org.hp.hpslib.jei.widget;

import net.minecraft.client.gui.GuiGraphicsExtractor;

// 滚动面板内部自定义内容绘制回调；坐标系原点已对齐滚动内容左上角并应用裁剪。
@FunctionalInterface
public interface ScrollContentDrawer {
    // visibleTop 与 visibleBottom 为当前滚动视口在内容坐标系中的可见 Y 范围，可用于跳过不可见元素。
    void draw(GuiGraphicsExtractor guiGraphics, int visibleTop, int visibleBottom);
}
