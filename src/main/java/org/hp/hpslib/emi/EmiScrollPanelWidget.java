package org.hp.hpslib.emi;

import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.widget.Bounds;
import dev.emi.emi.api.widget.SlotWidget;
import dev.emi.emi.api.widget.Widget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.hp.hpslib.render.HpslibUiTheme;
import org.hp.hpslib.render.JeiScrollbarAssets;
import org.hp.hpslib.render.PanelRenderer;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.List;
import java.util.function.Supplier;

// 通用 EMI 滚动面板控件，统一处理 Scissor 裁剪、JEI 风格原生滚动条、拖拽与滚轮消费，并支持子类扩展自绘内容。
public class EmiScrollPanelWidget extends Widget implements EmiScrollableWidget {
    private static final int DEFAULT_SCROLL_STEP = 18;

    protected final @Nullable EmiRecipe recipe;
    protected final List<EmiScrollEntry> entries;
    protected final int x;
    protected final int y;
    protected final int width;
    protected final int height;
    protected final int contentHeight;
    protected final int scrollStep;
    protected final boolean drawPanelBackground;
    protected final Supplier<HpslibUiTheme.PanelTheme> themeSupplier;

    private int scrollOffset;
    private boolean draggingScrollbar;
    private int scrollbarGrabOffset;

    public EmiScrollPanelWidget(
            @Nullable EmiRecipe recipe,
            List<EmiScrollEntry> entries,
            int x,
            int y,
            int width,
            int height
    ) {
        this(recipe, entries, x, y, width, height, computeContentHeight(entries, height), DEFAULT_SCROLL_STEP, true, HpslibUiTheme::current);
    }

    public EmiScrollPanelWidget(
            @Nullable EmiRecipe recipe,
            List<EmiScrollEntry> entries,
            int x,
            int y,
            int width,
            int height,
            int contentHeight,
            int scrollStep,
            boolean drawPanelBackground
    ) {
        this(recipe, entries, x, y, width, height, contentHeight, scrollStep, drawPanelBackground, HpslibUiTheme::current);
    }

    public EmiScrollPanelWidget(
            @Nullable EmiRecipe recipe,
            List<EmiScrollEntry> entries,
            int x,
            int y,
            int width,
            int height,
            int contentHeight,
            int scrollStep,
            boolean drawPanelBackground,
            @Nullable Supplier<HpslibUiTheme.PanelTheme> themeSupplier
    ) {
        this.recipe = recipe;
        this.entries = entries == null || entries.isEmpty() ? List.of() : List.copyOf(entries);
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.contentHeight = Math.max(height, contentHeight);
        this.scrollStep = Math.max(1, scrollStep);
        this.drawPanelBackground = drawPanelBackground;
        this.themeSupplier = themeSupplier != null ? themeSupplier : HpslibUiTheme::current;
    }

    // 便捷重载：自定义外观主题提供器，自动计算内容高度。
    public EmiScrollPanelWidget(
            @Nullable EmiRecipe recipe,
            List<EmiScrollEntry> entries,
            int x,
            int y,
            int width,
            int height,
            @Nullable Supplier<HpslibUiTheme.PanelTheme> themeSupplier
    ) {
        this(recipe, entries, x, y, width, height, computeContentHeight(entries, height), DEFAULT_SCROLL_STEP, true, themeSupplier);
    }

    @Override
    public Bounds getBounds() {
        return new Bounds(x, y, width, height);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float delta) {
        HpslibUiTheme.PanelTheme theme = themeSupplier.get();
        if (drawPanelBackground) {
            PanelRenderer.drawPanel(guiGraphics, x, y, width, height, theme);
        }
        Matrix4f matrix = guiGraphics.pose().last().pose();
        int screenX = Math.round(matrix.m30());
        int screenY = Math.round(matrix.m31());
        int scissorRight = screenX + x + Math.max(1, width - JeiScrollbarAssets.SCROLLBAR_EXTRA_WIDTH);
        guiGraphics.enableScissor(screenX + x + 1, screenY + y + 1, scissorRight, screenY + y + height - 1);

        Font font = Minecraft.getInstance().font;
        renderExtraViewport(guiGraphics, mouseX, mouseY, delta, scrollOffset);
        for (EmiScrollEntry entry : entries) {
            int drawY = y + entry.y() - scrollOffset;
            if (drawY + entry.height() < y || drawY > y + height) {
                continue;
            }
            if (entry.text() != null) {
                guiGraphics.drawString(font, entry.text(), x + entry.x(), drawY, entry.color(), false);
            } else if (entry.ingredient() != null && !entry.ingredient().isEmpty()) {
                createSlotWidget(entry, x + entry.x(), drawY).render(guiGraphics, mouseX, mouseY, delta);
            }
        }
        guiGraphics.disableScissor();
        drawScrollbar(guiGraphics);
    }

    @Override
    public List<ClientTooltipComponent> getTooltip(int mouseX, int mouseY) {
        if (!isInsideViewport(mouseX, mouseY)) {
            return List.of();
        }
        List<ClientTooltipComponent> extraTooltip = getExtraTooltip(mouseX, mouseY, scrollOffset);
        if (extraTooltip != null && !extraTooltip.isEmpty()) {
            return extraTooltip;
        }
        EmiScrollEntry hovered = findHoveredEntry(mouseX, mouseY);
        if (hovered == null || hovered.ingredient() == null || hovered.ingredient().isEmpty()) {
            return List.of();
        }
        return createSlotWidget(hovered, x + hovered.x(), y + hovered.y() - scrollOffset).getTooltip(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(int mouseX, int mouseY, int button) {
        if (button == 0 && getMaxScroll() > 0 && isOverScrollbar(mouseX, mouseY)) {
            draggingScrollbar = true;
            int thumbY = scrollbarThumbY();
            int thumbHeight = scrollbarThumbHeight();
            scrollbarGrabOffset = mouseY >= thumbY && mouseY < thumbY + thumbHeight
                    ? mouseY - thumbY
                    : thumbHeight / 2;
            updateScrollFromMouse(mouseY);
            return true;
        }
        if (!isInsideViewport(mouseX, mouseY)) {
            return false;
        }
        if (mouseClickedExtra(mouseX, mouseY, button, scrollOffset)) {
            return true;
        }
        EmiScrollEntry hovered = findHoveredEntry(mouseX, mouseY);
        if (hovered == null || hovered.ingredient() == null || hovered.ingredient().isEmpty()) {
            return false;
        }
        return createSlotWidget(hovered, x + hovered.x(), y + hovered.y() - scrollOffset).mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean hpslib$mouseScrolled(int mouseX, int mouseY, double amount) {
        if (!getBounds().contains(mouseX, mouseY) || getMaxScroll() <= 0) {
            return false;
        }
        // 内容可滚动且鼠标在面板内时，即便滚动到边界也消费事件，避免误触外层切页。
        scrollOffset = Mth.clamp(scrollOffset - (int) Math.round(amount * scrollStep), 0, getMaxScroll());
        return true;
    }

    @Override
    public boolean hpslib$mouseDragged(int mouseX, int mouseY, int button, double dragX, double dragY) {
        if (!draggingScrollbar || button != 0) {
            return false;
        }
        updateScrollFromMouse(mouseY);
        return true;
    }

    @Override
    public boolean hpslib$mouseReleased(int mouseX, int mouseY, int button) {
        if (!draggingScrollbar || button != 0) {
            return false;
        }
        draggingScrollbar = false;
        return true;
    }

    // 返回当前滚动像素偏移量。
    public int getScrollOffset() {
        return scrollOffset;
    }

    // 返回最大可滚动像素数。
    public int getMaxScroll() {
        return Math.max(0, contentHeight - height);
    }

    // 子类可覆写以在裁剪视口内绘制非标准物品条目（例如自定义群系图标或分组背景）。
    protected void renderExtraViewport(GuiGraphics guiGraphics, int mouseX, int mouseY, float delta, int currentScrollOffset) {
    }

    // 子类可覆写以提供自绘元素的悬停提示。
    protected List<ClientTooltipComponent> getExtraTooltip(int mouseX, int mouseY, int currentScrollOffset) {
        return List.of();
    }

    // 子类可覆写以响应自绘元素的点击交互。
    protected boolean mouseClickedExtra(int mouseX, int mouseY, int button, int currentScrollOffset) {
        return false;
    }

    protected boolean isInsideViewport(int mouseX, int mouseY) {
        return mouseX >= x && mouseX < x + width - JeiScrollbarAssets.SCROLLBAR_EXTRA_WIDTH
                && mouseY >= y && mouseY < y + height;
    }

    private SlotWidget createSlotWidget(EmiScrollEntry entry, int drawX, int drawY) {
        SlotWidget slot = new SlotWidget(entry.ingredient(), drawX, drawY)
                .drawBack(entry.drawSlotBackground());
        if (recipe != null) {
            slot.recipeContext(recipe);
        }
        for (Component line : entry.tooltip()) {
            slot.appendTooltip(line);
        }
        return slot;
    }

    private @Nullable EmiScrollEntry findHoveredEntry(int mouseX, int mouseY) {
        for (EmiScrollEntry entry : entries) {
            if (entry.ingredient() == null || entry.ingredient().isEmpty()) {
                continue;
            }
            int drawX = x + entry.x();
            int drawY = y + entry.y() - scrollOffset;
            if (mouseX >= drawX && mouseX < drawX + entry.width() && mouseY >= drawY && mouseY < drawY + entry.height()) {
                return entry;
            }
        }
        return null;
    }

    private void drawScrollbar(GuiGraphics guiGraphics) {
        HpslibUiTheme.PanelTheme theme = themeSupplier.get();
        int barX = scrollbarX();
        JeiScrollbarAssets.drawScrollbarTrack(guiGraphics, barX, y, JeiScrollbarAssets.SCROLLBAR_WIDTH, height, theme);
        int thumbHeight = scrollbarThumbHeight();
        int thumbY = scrollbarThumbY();
        JeiScrollbarAssets.drawScrollbarThumb(guiGraphics, barX + 1, thumbY, JeiScrollbarAssets.SCROLLBAR_WIDTH - 2, thumbHeight, theme);
    }

    private int scrollbarX() {
        return x + Math.max(0, width - JeiScrollbarAssets.SCROLLBAR_WIDTH);
    }

    private boolean isOverScrollbar(int mouseX, int mouseY) {
        int barX = scrollbarX();
        return mouseX >= barX && mouseX < barX + JeiScrollbarAssets.SCROLLBAR_WIDTH
                && mouseY >= y && mouseY < y + height;
    }

    private int scrollbarThumbHeight() {
        return JeiScrollbarAssets.computeThumbHeight(height, height, contentHeight);
    }

    private int scrollbarThumbY() {
        int maxScroll = getMaxScroll();
        float ratio = maxScroll <= 0 ? 0.0F : scrollOffset / (float) maxScroll;
        return JeiScrollbarAssets.computeThumbY(y, height, scrollbarThumbHeight(), ratio);
    }

    private void updateScrollFromMouse(int mouseY) {
        int maxScroll = getMaxScroll();
        if (maxScroll <= 0) {
            scrollOffset = 0;
            return;
        }
        int thumbHeight = scrollbarThumbHeight();
        int minY = y + 1;
        int maxY = y + height - 1 - thumbHeight;
        int travel = maxY - minY;
        if (travel <= 0) {
            scrollOffset = 0;
            return;
        }
        float ratio = Mth.clamp((mouseY - scrollbarGrabOffset - minY) / (float) travel, 0.0F, 1.0F);
        scrollOffset = Math.round(ratio * maxScroll);
    }

    private static int computeContentHeight(List<EmiScrollEntry> entries, int minHeight) {
        int maxY = 0;
        if (entries != null) {
            for (EmiScrollEntry entry : entries) {
                maxY = Math.max(maxY, entry.y() + entry.height());
            }
        }
        return Math.max(minHeight, maxY + 4);
    }
}
