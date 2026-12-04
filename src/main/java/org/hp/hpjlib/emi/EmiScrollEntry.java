package org.hp.hpjlib.emi;

import dev.emi.emi.api.stack.EmiIngredient;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.util.List;

// 表示 EMI 滚动面板中的单个可见条目（文本行或 EMI 原料槽位）。
public final class EmiScrollEntry {
    private final int x;
    private final int y;
    private final int width;
    private final int height;
    private final @Nullable FormattedCharSequence text;
    private final int color;
    private final @Nullable EmiIngredient ingredient;
    private final List<Component> tooltip;
    private final boolean drawSlotBackground;

    private EmiScrollEntry(
            int x,
            int y,
            int width,
            int height,
            @Nullable FormattedCharSequence text,
            int color,
            @Nullable EmiIngredient ingredient,
            List<Component> tooltip,
            boolean drawSlotBackground
    ) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.text = text;
        this.color = color;
        this.ingredient = ingredient;
        this.tooltip = tooltip == null || tooltip.isEmpty() ? List.of() : List.copyOf(tooltip);
        this.drawSlotBackground = drawSlotBackground;
    }

    // 创建单行文本条目。
    public static EmiScrollEntry text(int x, int y, int width, int height, FormattedCharSequence text, int color) {
        return new EmiScrollEntry(x, y, width, height, text, color, null, List.of(), false);
    }

    // 创建单行组件文本条目。
    public static EmiScrollEntry text(int x, int y, int width, int height, Component text, int color) {
        return text(x, y, width, height, text.getVisualOrderText(), color);
    }

    // 创建带标准槽位背景的 EMI 原料槽位条目。
    public static EmiScrollEntry slot(int x, int y, EmiIngredient ingredient, List<Component> tooltip) {
        return new EmiScrollEntry(x, y, 18, 18, null, 0xFFFFFFFF, ingredient, tooltip, true);
    }

    // 创建可选是否绘制槽位背景的 EMI 原料槽位条目。
    public static EmiScrollEntry slot(int x, int y, EmiIngredient ingredient, List<Component> tooltip, boolean drawSlotBackground) {
        return new EmiScrollEntry(x, y, 18, 18, null, 0xFFFFFFFF, ingredient, tooltip, drawSlotBackground);
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public @Nullable FormattedCharSequence text() {
        return text;
    }

    public int color() {
        return color;
    }

    public @Nullable EmiIngredient ingredient() {
        return ingredient;
    }

    public List<Component> tooltip() {
        return tooltip;
    }

    public boolean drawSlotBackground() {
        return drawSlotBackground;
    }
}
