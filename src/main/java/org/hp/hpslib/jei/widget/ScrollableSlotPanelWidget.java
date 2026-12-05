package org.hp.hpslib.jei.widget;

import com.mojang.blaze3d.platform.InputConstants;
import mezz.jei.api.gui.ingredient.IRecipeSlotDrawable;
import mezz.jei.api.gui.inputs.IJeiInputHandler;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import mezz.jei.api.gui.inputs.RecipeSlotUnderMouse;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.gui.widgets.ISlottedRecipeWidget;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.util.Mth;
import org.hp.hpslib.render.HpslibUiTheme;
import org.hp.hpslib.render.JeiScrollbarAssets;
import org.hp.hpslib.render.PanelRenderer;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2fStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

// 通用 JEI 可滚动槽位面板控件（适配 JEI 30+：getScreenRectangle 与 slot.draw(g, hovered)）。
public final class ScrollableSlotPanelWidget implements ISlottedRecipeWidget, IJeiInputHandler {
    private static final int SLOT_SIZE = 18;
    private static volatile boolean slotDrawWithHoverSupported = true;

    private final int x;
    private final int y;
    private final int width;
    private final int height;
    private final int viewportX;
    private final int viewportY;
    private final int viewportWidth;
    private final int viewportHeight;
    private final int contentHeight;
    private final int scrollStep;
    private final boolean drawPanelBackground;
    private final boolean alwaysShowScrollbarThumb;
    private final List<IRecipeSlotDrawable> fixedSlots;
    private final List<SlotPlacement> fixedPlacements;
    private final List<IRecipeSlotDrawable> scrollSlots;
    private final List<SlotPlacement> scrollPlacements;
    private final Consumer<GuiGraphicsExtractor> fixedContentDrawer;
    private final ScrollContentDrawer scrollContentDrawer;
    private final Supplier<HpslibUiTheme.PanelTheme> themeSupplier;

    private final ScreenPosition position;
    private final ScreenRectangle area;
    private final ScreenRectangle viewportArea;
    private final ScreenRectangle contentsArea;
    private final ScreenRectangle scrollbarArea;

    private double dragOriginY = -1.0D;
    private float scrollOffsetY = 0.0F;

    private ScrollableSlotPanelWidget(Builder builder) {
        this.x = builder.x;
        this.y = builder.y;
        this.width = builder.width;
        this.height = builder.height;
        this.viewportX = builder.viewportX;
        this.viewportY = builder.viewportY;
        this.viewportWidth = builder.viewportWidth;
        this.viewportHeight = builder.viewportHeight;
        this.contentHeight = Math.max(0, builder.contentHeight);
        this.scrollStep = Math.max(1, builder.scrollStep);
        this.drawPanelBackground = builder.drawPanelBackground;
        this.alwaysShowScrollbarThumb = builder.alwaysShowScrollbarThumb;
        this.fixedSlots = List.copyOf(builder.fixedSlots);
        this.fixedPlacements = List.copyOf(builder.fixedPlacements);
        this.scrollSlots = List.copyOf(builder.scrollSlots);
        this.scrollPlacements = List.copyOf(builder.scrollPlacements);
        this.fixedContentDrawer = builder.fixedContentDrawer;
        this.scrollContentDrawer = builder.scrollContentDrawer;
        this.themeSupplier = builder.themeSupplier != null ? builder.themeSupplier : HpslibUiTheme::current;

        this.position = new ScreenPosition(this.x, this.y);
        this.area = new ScreenRectangle(this.x, this.y, this.width, this.height);
        this.viewportArea = new ScreenRectangle(this.viewportX, this.viewportY, this.viewportWidth, this.viewportHeight);
        int contentWidth = Math.max(0, this.viewportWidth - JeiScrollbarAssets.SCROLLBAR_EXTRA_WIDTH);
        this.contentsArea = new ScreenRectangle(this.viewportX, this.viewportY, contentWidth, this.viewportHeight);
        int scrollbarX = this.viewportX + Math.max(0, this.viewportWidth - JeiScrollbarAssets.SCROLLBAR_WIDTH);
        this.scrollbarArea = new ScreenRectangle(scrollbarX, this.viewportY, JeiScrollbarAssets.SCROLLBAR_WIDTH, this.viewportHeight);

        syncFixedSlotPositions();
        syncScrollSlotPositions();
    }

    // 创建滚动面板构建器；x、y、width、height 为控件在配方内的局部区域。
    public static Builder builder(int x, int y, int width, int height) {
        return new Builder(x, y, width, height);
    }

    // 一次性向 JEI 配方扩展构建器注册该控件及其输入处理器，避免遗漏输入注册。
    public ScrollableSlotPanelWidget register(IRecipeExtrasBuilder builder) {
        List<IRecipeSlotDrawable> managedSlots = new ArrayList<>(fixedSlots.size() + scrollSlots.size());
        managedSlots.addAll(fixedSlots);
        managedSlots.addAll(scrollSlots);
        return register(builder, managedSlots);
    }

    // 显式指定由该滚动控件接管的槽位列表并同时注册输入处理器。
    public ScrollableSlotPanelWidget register(IRecipeExtrasBuilder builder, List<IRecipeSlotDrawable> managedSlots) {
        builder.addSlottedWidget(this, managedSlots);
        builder.addInputHandler(this);
        return this;
    }

    @Override
    public ScreenPosition getPosition() {
        return position;
    }

    @Override
    public ScreenRectangle getArea() {
        return area;
    }

    @Override
    public ScreenRectangle getScreenRectangle() {
        return getArea();
    }

    @Override
    public void drawWidget(GuiGraphicsExtractor guiGraphics, double mouseX, double mouseY) {
        HpslibUiTheme.PanelTheme theme = themeSupplier.get();
        if (drawPanelBackground) {
            PanelRenderer.drawPanel(guiGraphics, viewportX, viewportY, viewportWidth, viewportHeight, theme);
        }
        if (fixedContentDrawer != null) {
            fixedContentDrawer.accept(guiGraphics);
        }
        drawFixedSlots(guiGraphics, mouseX, mouseY);

        JeiScrollbarAssets.drawScrollbarTrack(
                guiGraphics,
                scrollbarArea.left(),
                scrollbarArea.top(),
                scrollbarArea.width(),
                scrollbarArea.height(),
                theme
        );
        if (alwaysShowScrollbarThumb || getHiddenAmount() > 0) {
            ScreenRectangle thumb = getScrollbarThumbArea();
            JeiScrollbarAssets.drawScrollbarThumb(guiGraphics, thumb.left(), thumb.top(), thumb.width(), thumb.height(), theme);
        }

        Matrix3x2fStack poseStack = guiGraphics.pose();
        guiGraphics.enableScissor(
                contentsArea.left() + 1,
                contentsArea.top() + 1,
                contentsArea.right(),
                contentsArea.bottom() - 1
        );
        int scrollPixels = getScrollPixels();

        if (scrollContentDrawer != null) {
            poseStack.pushMatrix();
            poseStack.translate(viewportX, viewportY - scrollPixels);
            scrollContentDrawer.draw(guiGraphics, scrollPixels, scrollPixels + viewportHeight);
            poseStack.popMatrix();
        }

        poseStack.pushMatrix();
        poseStack.translate(0.0F, -scrollPixels);
        drawScrollSlots(guiGraphics, mouseX, mouseY, scrollPixels);
        poseStack.popMatrix();
        guiGraphics.disableScissor();
    }

    @Override
    public Optional<RecipeSlotUnderMouse> getSlotUnderMouse(double mouseX, double mouseY) {
        for (int index = 0; index < Math.min(fixedSlots.size(), fixedPlacements.size()); index++) {
            IRecipeSlotDrawable slot = fixedSlots.get(index);
            if (slot.isMouseOver(mouseX, mouseY)) {
                return Optional.of(new RecipeSlotUnderMouse(slot, position));
            }
        }
        if (!contains(contentsArea, mouseX, mouseY)) {
            return Optional.empty();
        }
        int scrollPixels = getScrollPixels();
        double adjustedMouseY = mouseY + scrollPixels;
        for (int index = 0; index < Math.min(scrollSlots.size(), scrollPlacements.size()); index++) {
            IRecipeSlotDrawable slot = scrollSlots.get(index);
            if (slot.isMouseOver(mouseX, adjustedMouseY)) {
                return Optional.of(new RecipeSlotUnderMouse(slot, new ScreenPosition(x, y - scrollPixels)));
            }
        }
        return Optional.empty();
    }

    @Override
    public boolean handleInput(double mouseX, double mouseY, IJeiUserInput userInput) {
        if (userInput.getKey().getValue() != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }
        if (!userInput.isSimulate()) {
            dragOriginY = -1.0D;
        }
        if (!contains(scrollbarArea, mouseX, mouseY) || getHiddenAmount() <= 0) {
            return false;
        }
        if (userInput.isSimulate()) {
            ScreenRectangle thumb = getScrollbarThumbArea();
            if (!contains(thumb, mouseX, mouseY)) {
                moveScrollbarCenterTo(thumb, mouseY);
                thumb = getScrollbarThumbArea();
            }
            dragOriginY = mouseY - thumb.top();
        }
        return true;
    }

    @Override
    public boolean handleMouseScrolled(double mouseX, double mouseY, double scrollDeltaX, double scrollDeltaY) {
        int hidden = getHiddenAmount();
        if (hidden > 0 && contains(viewportArea, mouseX, mouseY)) {
            float scrollAmount = (float) (scrollDeltaY * scrollStep / (double) hidden);
            scrollOffsetY = Mth.clamp(scrollOffsetY - scrollAmount, 0.0F, 1.0F);
            return true;
        }
        return false;
    }

    @Override
    public boolean handleMouseDragged(double mouseX, double mouseY, InputConstants.Key mouseKey, double dragX, double dragY) {
        if (dragOriginY < 0.0D || mouseKey.getValue() != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }
        ScreenRectangle thumb = getScrollbarThumbArea();
        moveScrollbarTo(thumb, mouseY - dragOriginY);
        return true;
    }

    // 返回当前已向下滚动的像素偏移量。
    public int getScrollPixels() {
        return Math.round(getHiddenAmount() * scrollOffsetY);
    }

    // 返回内容超出可视区高度的隐藏像素量。
    public int getHiddenAmount() {
        return Math.max(0, contentHeight - viewportHeight);
    }

    private void syncFixedSlotPositions() {
        int count = Math.min(fixedSlots.size(), fixedPlacements.size());
        for (int index = 0; index < count; index++) {
            SlotPlacement placement = fixedPlacements.get(index);
            fixedSlots.get(index).setPosition(placement.x(), placement.y());
        }
    }

    private void syncScrollSlotPositions() {
        int count = Math.min(scrollSlots.size(), scrollPlacements.size());
        for (int index = 0; index < count; index++) {
            SlotPlacement placement = scrollPlacements.get(index);
            scrollSlots.get(index).setPosition(viewportX + placement.x(), viewportY + placement.y());
        }
    }

    private void drawFixedSlots(GuiGraphicsExtractor guiGraphics, double mouseX, double mouseY) {
        int count = Math.min(fixedSlots.size(), fixedPlacements.size());
        for (int index = 0; index < count; index++) {
            IRecipeSlotDrawable slot = fixedSlots.get(index);
            SlotPlacement placement = fixedPlacements.get(index);
            slot.setPosition(placement.x(), placement.y());
            drawSlot(slot, guiGraphics, slot.isMouseOver(mouseX, mouseY));
        }
    }

    private void drawScrollSlots(GuiGraphicsExtractor guiGraphics, double mouseX, double mouseY, int scrollPixels) {
        boolean insideViewport = contains(contentsArea, mouseX, mouseY);
        double adjustedMouseY = mouseY + scrollPixels;
        int count = Math.min(scrollSlots.size(), scrollPlacements.size());
        for (int index = 0; index < count; index++) {
            IRecipeSlotDrawable slot = scrollSlots.get(index);
            SlotPlacement placement = scrollPlacements.get(index);
            int slotY = viewportY + placement.y();
            // 始终同步槽位坐标，避免屏外槽位残留旧坐标抢占悬停命中。
            slot.setPosition(viewportX + placement.x(), slotY);
            int drawnY = slotY - scrollPixels;
            if (drawnY + SLOT_SIZE <= viewportY || drawnY >= viewportY + viewportHeight) {
                continue;
            }
            boolean hovered = insideViewport && slot.isMouseOver(mouseX, adjustedMouseY);
            drawSlot(slot, guiGraphics, hovered);
        }
    }

    // 优先使用 JEI 29.12+/30.1+ 的双参 draw(g, hovered)，在更旧版本（29.5~29.6、30.0）自动回退单参绘制。
    private static void drawSlot(IRecipeSlotDrawable slot, GuiGraphicsExtractor guiGraphics, boolean hovered) {
        if (slotDrawWithHoverSupported) {
            try {
                slot.draw(guiGraphics, hovered);
                return;
            } catch (NoSuchMethodError ignored) {
                slotDrawWithHoverSupported = false;
            }
        }
        slot.draw(guiGraphics);
        if (hovered) {
            slot.drawHoverOverlays(guiGraphics);
        }
    }

    private ScreenRectangle getScrollbarThumbArea() {
        int thumbHeight = JeiScrollbarAssets.computeThumbHeight(scrollbarArea.height(), viewportHeight, contentHeight);
        int thumbY = JeiScrollbarAssets.computeThumbY(scrollbarArea.top(), scrollbarArea.height(), thumbHeight, scrollOffsetY);
        return new ScreenRectangle(scrollbarArea.left() + 1, thumbY, Math.max(0, scrollbarArea.width() - 2), thumbHeight);
    }

    private void moveScrollbarCenterTo(ScreenRectangle thumb, double centerY) {
        moveScrollbarTo(thumb, centerY - thumb.height() / 2.0D);
    }

    private void moveScrollbarTo(ScreenRectangle thumb, double topY) {
        int minY = scrollbarArea.top() + 1;
        int maxY = scrollbarArea.bottom() - 1 - thumb.height();
        int totalSpace = maxY - minY;
        if (totalSpace <= 0) {
            scrollOffsetY = 0.0F;
            return;
        }
        scrollOffsetY = Mth.clamp((float) ((topY - minY) / (double) totalSpace), 0.0F, 1.0F);
    }

    private static boolean contains(ScreenRectangle rect, double mouseX, double mouseY) {
        return mouseX >= rect.left() && mouseX < rect.right() && mouseY >= rect.top() && mouseY < rect.bottom();
    }

    // 滚动面板构建器，新增可选项时只追加方法，保证向后二进制兼容。
    public static final class Builder {
        private final int x;
        private final int y;
        private final int width;
        private final int height;
        private int viewportX;
        private int viewportY;
        private int viewportWidth;
        private int viewportHeight;
        private int contentHeight;
        private int scrollStep = 18;
        private boolean drawPanelBackground = true;
        private boolean alwaysShowScrollbarThumb = true;
        private List<IRecipeSlotDrawable> fixedSlots = new ArrayList<>();
        private List<SlotPlacement> fixedPlacements = new ArrayList<>();
        private List<IRecipeSlotDrawable> scrollSlots = new ArrayList<>();
        private List<SlotPlacement> scrollPlacements = new ArrayList<>();
        private Consumer<GuiGraphicsExtractor> fixedContentDrawer;
        private ScrollContentDrawer scrollContentDrawer;
        private Supplier<HpslibUiTheme.PanelTheme> themeSupplier = HpslibUiTheme::current;

        private Builder(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.viewportX = 0;
            this.viewportY = 0;
            this.viewportWidth = width;
            this.viewportHeight = height;
            this.contentHeight = height;
        }

        // 指定实际可滚动子区域（控件局部坐标），适合同一控件内同时存在固定层和滚动层的页面。
        public Builder viewportBounds(int viewportX, int viewportY, int viewportWidth, int viewportHeight) {
            this.viewportX = viewportX;
            this.viewportY = viewportY;
            this.viewportWidth = viewportWidth;
            this.viewportHeight = viewportHeight;
            return this;
        }

        // 设置滚动内容的像素总高度。
        public Builder contentHeight(int contentHeight) {
            this.contentHeight = contentHeight;
            return this;
        }

        // 设置鼠标滚轮每格滚动的像素步长，默认 18 像素。
        public Builder scrollStep(int scrollStep) {
            this.scrollStep = scrollStep;
            return this;
        }

        // 控制是否由控件自动绘制滚动面板背景，默认开启。
        public Builder drawPanel(boolean drawPanelBackground) {
            this.drawPanelBackground = drawPanelBackground;
            return this;
        }

        // 控制内容未溢出时是否仍显示满高滑块，默认开启以贴合 JEI 原生视觉。
        public Builder alwaysShowScrollbarThumb(boolean alwaysShowScrollbarThumb) {
            this.alwaysShowScrollbarThumb = alwaysShowScrollbarThumb;
            return this;
        }

        // 注册不随滚动移动的固定槽位及其控件局部坐标。
        public Builder fixedSlots(List<IRecipeSlotDrawable> slots, List<SlotPlacement> placements) {
            this.fixedSlots = new ArrayList<>(Objects.requireNonNull(slots, "slots"));
            this.fixedPlacements = new ArrayList<>(Objects.requireNonNull(placements, "placements"));
            return this;
        }

        // 注册滚动区内的槽位及其相对于滚动内容左上角的坐标。
        public Builder slots(List<IRecipeSlotDrawable> slots, List<SlotPlacement> placements) {
            this.scrollSlots = new ArrayList<>(Objects.requireNonNull(slots, "slots"));
            this.scrollPlacements = new ArrayList<>(Objects.requireNonNull(placements, "placements"));
            return this;
        }

        // 设置固定层自定义绘制逻辑，绘制在滚动面板背景之后、固定槽位之前。
        public Builder fixedContentDrawer(Consumer<GuiGraphicsExtractor> fixedContentDrawer) {
            this.fixedContentDrawer = fixedContentDrawer;
            return this;
        }

        // 设置滚动区自定义内容绘制逻辑，绘制在裁剪和滚动平移之内、滚动槽位之前。
        public Builder contentDrawer(ScrollContentDrawer scrollContentDrawer) {
            this.scrollContentDrawer = scrollContentDrawer;
            return this;
        }

        // 设置外观主题提供器，未指定时自动跟随 HPSlib 全局外观主题。
        public Builder theme(@Nullable Supplier<HpslibUiTheme.PanelTheme> themeSupplier) {
            this.themeSupplier = themeSupplier != null ? themeSupplier : HpslibUiTheme::current;
            return this;
        }

        public ScrollableSlotPanelWidget build() {
            return new ScrollableSlotPanelWidget(this);
        }
    }
}
