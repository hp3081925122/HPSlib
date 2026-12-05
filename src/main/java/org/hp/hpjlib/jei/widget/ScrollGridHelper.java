package org.hp.hpjlib.jei.widget;

import mezz.jei.api.gui.ingredient.IRecipeSlotDrawable;
import mezz.jei.api.gui.placement.IPlaceable;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import org.hp.hpjlib.layout.JeiLayout;

import java.util.List;

// 封装 JEI 原生滚动网格控件及其精确背景面板的添加逻辑。
public final class ScrollGridHelper {
    private ScrollGridHelper() {
    }

    // 先添加精确尺寸的背景面板，再叠加 JEI 原生滚动网格控件，避免尺寸估算错位。
    public static void addFramedScrollGrid(
            IRecipeExtrasBuilder builder,
            List<IRecipeSlotDrawable> slots,
            int panelX,
            int panelY,
            int columns,
            int visibleRows,
            int padding
    ) {
        int safePadding = Math.max(0, padding);
        int panelWidth = JeiLayout.scrollGridWidth(columns) + safePadding * 2;
        int panelHeight = JeiLayout.scrollGridHeight(visibleRows) + safePadding * 2;
        builder.addWidget(new StaticPanelWidget(panelX, panelY, panelWidth, panelHeight));
        addScrollGrid(builder, slots, panelX + safePadding, panelY + safePadding, columns, visibleRows);
    }

    // 添加不带背景面板的 JEI 原生滚动网格控件。
    public static void addScrollGrid(
            IRecipeExtrasBuilder builder,
            List<IRecipeSlotDrawable> slots,
            int gridX,
            int gridY,
            int columns,
            int visibleRows
    ) {
        if (slots == null || slots.isEmpty() || columns <= 0 || visibleRows <= 0) {
            return;
        }
        // 通过父接口 IPlaceable 调用 setPosition，避免新版 IScrollGridWidget 协变返回重载在旧版 JEI 上触发 NoSuchMethodError。
        IPlaceable<?> scrollGrid = builder.addScrollGridWidget(slots, columns, visibleRows);
        scrollGrid.setPosition(gridX, gridY);
    }
}
