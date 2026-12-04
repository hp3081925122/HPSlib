package org.hp.hpjlib.render;

import net.minecraft.client.gui.GuiGraphicsExtractor;

// 提供各 JEI 附属统一使用的背景面板与标准槽位框绘制方法。
public final class PanelRenderer {
    public static final int STANDARD_SLOT_SIZE = 18;

    private PanelRenderer() {
    }

    // 绘制浅灰凹陷面板背景与立体描边。
    public static void drawPanel(GuiGraphicsExtractor guiGraphics, int x, int y, int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        guiGraphics.fill(x, y, x + width, y + height, 0xFFE3E3E3);
        guiGraphics.fill(x, y, x + width, y + 1, 0xFFF8F8F8);
        guiGraphics.fill(x, y, x + 1, y + height, 0xFFF8F8F8);
        guiGraphics.fill(x + width - 1, y, x + width, y + height, 0xFF8A8A8A);
        guiGraphics.fill(x, y + height - 1, x + width, y + height, 0xFF8A8A8A);
    }

    // 绘制 18x18 标准凹陷物品槽位边框。
    public static void drawSlotFrame(GuiGraphicsExtractor guiGraphics, int x, int y) {
        guiGraphics.fill(x, y, x + STANDARD_SLOT_SIZE, y + STANDARD_SLOT_SIZE, 0xFF6F6F6F);
        guiGraphics.fill(x + 1, y + 1, x + STANDARD_SLOT_SIZE - 1, y + STANDARD_SLOT_SIZE - 1, 0xFFCACACA);
        guiGraphics.fill(x + 1, y + 1, x + STANDARD_SLOT_SIZE - 2, y + 2, 0xFFE7E7E7);
        guiGraphics.fill(x + 1, y + 1, x + 2, y + STANDARD_SLOT_SIZE - 2, 0xFFE7E7E7);
        guiGraphics.fill(x + 2, y + STANDARD_SLOT_SIZE - 2, x + STANDARD_SLOT_SIZE - 1, y + STANDARD_SLOT_SIZE - 1, 0xFF8B8B8B);
        guiGraphics.fill(x + STANDARD_SLOT_SIZE - 2, y + 2, x + STANDARD_SLOT_SIZE - 1, y + STANDARD_SLOT_SIZE - 2, 0xFF8B8B8B);
    }
}
