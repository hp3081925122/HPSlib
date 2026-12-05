package org.hp.hpslib.jei.widget;

import mezz.jei.api.gui.widgets.IRecipeWidget;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenPosition;
import org.hp.hpslib.render.HpslibUiTheme;
import org.hp.hpslib.render.PanelRenderer;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

// 固定尺寸背景面板控件，用于在 createRecipeExtras 中与滚动网格保持同一次缓存布局尺寸。
public final class StaticPanelWidget implements IRecipeWidget {
    private final ScreenPosition position;
    private final int width;
    private final int height;
    private final Supplier<HpslibUiTheme.PanelTheme> themeSupplier;

    public StaticPanelWidget(int x, int y, int width, int height) {
        this(x, y, width, height, HpslibUiTheme::current);
    }

    public StaticPanelWidget(int x, int y, int width, int height, @Nullable Supplier<HpslibUiTheme.PanelTheme> themeSupplier) {
        this.position = new ScreenPosition(x, y);
        this.width = width;
        this.height = height;
        this.themeSupplier = themeSupplier != null ? themeSupplier : HpslibUiTheme::current;
    }

    @Override
    public ScreenPosition getPosition() {
        return position;
    }

    @Override
    public void drawWidget(GuiGraphicsExtractor guiGraphics, double mouseX, double mouseY) {
        PanelRenderer.drawPanel(guiGraphics, 0, 0, width, height, themeSupplier.get());
    }
}
