package org.hp.hpslib.creative;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.CreativeTabsScreenPage;
import org.hp.hpslib.Hpslib;
import org.hp.hpslib.creative.HpsCreativeTabFilters.Filter;
import org.hp.hpslib.creative.HpsCreativeTabFilters.Layout;

/** 跨界面只记住已注册的筛选条件，按钮和物品列表随界面释放。 */
@EventBusSubscriber(modid = Hpslib.MOD_ID, value = Dist.CLIENT)
public final class CreativeFilterBar {
    private static final ResourceLocation TAB = ResourceLocation.withDefaultNamespace("advancements/tab_left_middle");
    private static final ResourceLocation SELECTED_TAB = ResourceLocation.withDefaultNamespace("advancements/tab_left_middle_selected");
    private static final ResourceLocation RIGHT_TAB = ResourceLocation.withDefaultNamespace("advancements/tab_right_middle");
    private static final ResourceLocation SELECTED_RIGHT_TAB = ResourceLocation.withDefaultNamespace("advancements/tab_right_middle_selected");
    private static final ResourceLocation ARROWS = ResourceLocation.fromNamespaceAndPath(
            Hpslib.MOD_ID, "textures/gui/creative_filter_arrows.png");
    // 原版侧标签有四列像素与容器边框衔接，这部分不占用容器内的点击区域。
    private static final int WIDTH = 28, HEIGHT = 28, SPRITE_WIDTH = 32, STEP = HEIGHT + 1, TOP = 16;
    private static final int TAB_INSET = SPRITE_WIDTH - WIDTH;
    private static final int ARROW_WIDTH = WIDTH - TAB_INSET;
    private enum Kind { TYPE, ARROW, GROUP }
    private record Selection(Layout layout, Filter type, Filter group) {}
    private static Selection lastSelection;

    private final CreativeModeInventoryScreen screen;
    private final List<FilterButton> buttons = new ArrayList<>();
    private List<Rect2i> bounds = List.of();
    private CreativeModeTab tab;
    private CreativeTabsScreenPage page;
    private Collection<ItemStack> tabContents;
    private List<ItemStack> unfiltered = List.of();
    private Filter selected;
    private Filter group;
    private Layout layout;
    private boolean expanded;
    private int filteredSize;
    private int capturedButton = -1;

    private CreativeFilterBar(CreativeModeInventoryScreen screen) {
        this.screen = screen;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        lastSelection = null;
    }

    @SubscribeEvent
    public static void init(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof CreativeModeInventoryScreen screen) || screen.getCurrentPage() == null) return;
        int count = HpsCreativeTabFilters.buttonCount();
        if (count == 0) return;
        CreativeFilterBar bar = new CreativeFilterBar(screen);
        for (int i = 0; i < count; i++) {
            FilterButton button = new FilterButton(bar);
            bar.buttons.add(button);
            event.addListener(button);
        }
        bar.sync();
    }

    private static CreativeFilterBar find(Screen screen) {
        if (screen instanceof CreativeModeInventoryScreen) {
            for (var child : screen.children()) {
                if (child instanceof FilterButton button) return button.bar;
            }
        }
        return null;
    }

    @SubscribeEvent
    public static void beforeRender(ScreenEvent.Render.Pre event) {
        CreativeFilterBar bar = find(event.getScreen());
        if (bar == null) return;
        bar.sync();
        // 恰好五行时，原版在缩放后会把行号除以零。只修正已接入且正在显示的标签页。
        if (!bar.bounds.isEmpty() && !Float.isFinite(bar.screen.scrollOffs)) {
            Hpslib.LOGGER.debug("Reset invalid creative scroll offset for {} entries", bar.screen.getMenu().items.size());
            bar.screen.scrollOffs = 0;
            bar.screen.getMenu().scrollTo(0);
        }
    }

    // 左侧按钮在容器边框之外，按下和松开必须一起消费，避免原版把光标上的物品丢到地上。
    @SubscribeEvent
    public static void press(ScreenEvent.MouseButtonPressed.Pre event) {
        CreativeFilterBar bar = find(event.getScreen());
        if (bar == null) return;
        bar.sync();
        for (FilterButton button : bar.buttons) {
            if (!button.isMouseOver(event.getMouseX(), event.getMouseY())) continue;
            bar.capturedButton = event.getButton();
            button.mouseClicked(event.getMouseX(), event.getMouseY(), event.getButton());
            event.setCanceled(true);
            return;
        }
        if (bar.expanded) {
            bar.expanded = false;
            bar.positionButtons();
        }
    }

    @SubscribeEvent
    public static void release(ScreenEvent.MouseButtonReleased.Pre event) {
        CreativeFilterBar bar = find(event.getScreen());
        if (bar != null && bar.capturedButton == event.getButton()) {
            bar.capturedButton = -1;
            event.setCanceled(true);
        }
    }

    static List<Rect2i> areas(CreativeModeInventoryScreen screen) {
        CreativeFilterBar bar = find(screen);
        if (bar == null) return List.of();
        bar.sync();
        return bar.bounds;
    }

    private void sync() {
        CreativeModeTab current = CreativeModeInventoryScreen.selectedTab;
        CreativeTabsScreenPage currentPage = screen.getCurrentPage();
        // 原版重选同一标签或重建内容时会自行填回完整列表，旧快照不再适用。
        boolean filtering = selected != null || group != null;
        boolean rebuilt = filtering && (screen.getMenu().items.size() != filteredSize
                || tab.getDisplayItems() != tabContents);
        if (tab == current && page == currentPage && !rebuilt) return;
        // NeoForge 翻页箭头只切换页签栏，不会同时切换物品列表。
        if (tab == current && filtering && !rebuilt) replaceItems(unfiltered);
        if (page != null && page != currentPage) lastSelection = null;
        expanded = false;
        unfiltered = List.of();
        tabContents = null;
        tab = current;
        page = currentPage;
        layout = page.getVisibleTabs().contains(tab) ? HpsCreativeTabFilters.filtersFor(tab) : null;
        // 每个标签页只注册一次布局。重开时用新界面的完整列表恢复两层筛选。
        if (lastSelection != null && lastSelection.layout() == layout) {
            selected = lastSelection.type();
            group = lastSelection.group();
            applyFilters();
        } else {
            lastSelection = null;
            selected = null;
            group = null;
        }
        positionButtons();
    }

    private void positionButtons() {
        List<Rect2i> visible = new ArrayList<>();
        for (FilterButton button : buttons) {
            button.visible = button.active = false;
        }
        int rows = Math.max(1, (screen.getYSize() - TOP) / STEP);
        int left = screen.getGuiLeft() - WIDTH;
        int top = screen.getGuiTop();
        if (layout != null) {
            // 展开时让出左侧的额外列，避免分组选项和换列后的类型按钮重叠。
            for (int i = 0; i < layout.types().size() && (!expanded || i < rows); i++) {
                int x = left - (i / rows) * SPRITE_WIDTH;
                int y = top + TOP + (i % rows) * STEP;
                buttons.get(i).place(visible, Kind.TYPE, layout.types().get(i), x, y);
            }
            if (!layout.groups().isEmpty()) {
                int index = layout.types().size();
                int y = Math.max(0, top - HEIGHT);
                int arrowX = screen.getGuiLeft() - ARROW_WIDTH;
                buttons.get(index++).place(visible, Kind.ARROW, group, arrowX, y);
                if (expanded) {
                    int groupRows = Math.max(1, (screen.height - y + 1) / STEP);
                    for (int i = 0; i < layout.groups().size(); i++) {
                        int x = left - 1 - (1 + i / groupRows) * (WIDTH + 1);
                        buttons.get(index++).place(visible, Kind.GROUP, layout.groups().get(i),
                                x, y + (i % groupRows) * STEP);
                    }
                }
            }
        }
        for (FilterButton button : buttons) {
            if (!button.visible && screen.getFocused() == button) screen.setFocused(null);
        }
        bounds = List.copyOf(visible);
    }

    private void toggle(Kind kind, Filter filter) {
        if (layout == null || tab != CreativeModeInventoryScreen.selectedTab || page != screen.getCurrentPage()) return;
        if (kind == Kind.ARROW) {
            expanded = !expanded;
            positionButtons();
            return;
        }
        expanded = false;
        if (kind == Kind.GROUP) group = group == filter ? null : filter;
        else selected = selected == filter ? null : filter;
        if (selected == null && group == null) {
            lastSelection = null;
            replaceItems(unfiltered);
            unfiltered = List.of();
            tabContents = null;
        } else {
            lastSelection = new Selection(layout, selected, group);
            applyFilters();
        }
        positionButtons();
    }

    private void applyFilters() {
        if (tabContents == null) {
            // 两层筛选共享完整顺序，切换其中一层时不在旧结果上继续删减。
            unfiltered = List.copyOf(screen.getMenu().items);
            tabContents = tab.getDisplayItems();
        }
        List<ItemStack> matches = unfiltered.stream()
                .filter(stack -> group == null || group.matches().test(stack))
                .filter(stack -> selected == null || selected.matches().test(stack)).toList();
        replaceItems(matches);
        filteredSize = matches.size();
    }

    private void replaceItems(List<ItemStack> items) {
        var menu = screen.getMenu();
        menu.items.clear();
        menu.items.addAll(items);
        screen.scrollOffs = 0;
        menu.scrollTo(0);
    }

    private static final class FilterButton extends AbstractButton {
        private final CreativeFilterBar bar;
        private Filter filter;
        private Kind kind;
        private Tooltip hint;

        FilterButton(CreativeFilterBar bar) {
            super(0, 0, WIDTH, HEIGHT, Component.empty());
            this.bar = bar;
        }

        void place(List<Rect2i> areas, Kind kind, Filter filter, int x, int y) {
            if (x < 0 || y < 0 || y + HEIGHT > bar.screen.height) return;
            this.kind = kind;
            this.filter = filter;
            setWidth(kind == Kind.ARROW ? ARROW_WIDTH : WIDTH);
            setX(x);
            setY(y);
            setMessage(kind == Kind.ARROW ? bar.layout.title() : filter.label());
            hint = Tooltip.create(filter == null ? getMessage() : filter.label());
            visible = active = true;
            areas.add(new Rect2i(x, y, getWidth(), HEIGHT));
        }

        @Override
        public void onPress() {
            bar.toggle(kind, filter);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }

        private void drawDetachedTab(GuiGraphics graphics, boolean selected) {
            // 取原版左右页签各自封口的一半，去掉未选中贴图外侧的透明占位。
            int inset = selected ? 0 : TAB_INSET;
            int half = getWidth() / 2;
            graphics.blitSprite(selected ? SELECTED_TAB : TAB, SPRITE_WIDTH, HEIGHT,
                    inset, 0, getX(), getY(), half, HEIGHT);
            graphics.blitSprite(selected ? SELECTED_RIGHT_TAB : RIGHT_TAB, SPRITE_WIDTH, HEIGHT,
                    SPRITE_WIDTH - inset - half, 0, getX() + half, getY(), half, HEIGHT);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            // 鼠标悬停沿用创造栏页签的光标定位，键盘聚焦保留原版按钮定位。
            setTooltip(isHovered() ? null : hint);
            if (isHovered()) {
                bar.screen.setTooltipForNextRenderPass(hint, DefaultTooltipPositioner.INSTANCE, true);
            }
            boolean selected = switch (kind) {
                case TYPE -> filter == bar.selected;
                case GROUP -> filter == bar.group;
                case ARROW -> bar.expanded || filter != null;
            };
            boolean attached = kind == Kind.TYPE && getX() + WIDTH == bar.screen.getGuiLeft();
            if (attached) {
                graphics.blitSprite(selected ? SELECTED_TAB : TAB, getX(), getY(), SPRITE_WIDTH, HEIGHT);
            } else {
                drawDetachedTab(graphics, selected);
            }
            int iconX = getX() + (attached && !selected ? 8 : (getWidth() - 16) / 2);
            int iconY = getY() + 6;
            boolean showGroupIcon = kind == Kind.ARROW && filter != null && !bar.expanded;
            if (isFocused()) {
                int focusX = showGroupIcon ? getX() + 1 : iconX - 1;
                int focusWidth = showGroupIcon ? getWidth() - 2 : 18;
                graphics.renderOutline(focusX, iconY - 1, focusWidth, 18, 0xFFFFFFFF);
            }
            if (kind == Kind.ARROW) {
                // 左右两列分别用于展开和收起。已选分组时用下排的小箭头给物品图标留位。
                int u = bar.expanded ? 16 : 0;
                if (!showGroupIcon) {
                    graphics.blit(ARROWS, iconX, iconY, u, 0, 16, 16, 32, 26);
                    return;
                }
                graphics.blit(ARROWS, getX() + 2, iconY + 3, u, 16, 8, 10, 32, 26);
                // 小箭头和分组图标共用缩窄后的页签，两边各留两像素。
                graphics.pose().pushPose();
                graphics.pose().translate(getX() + 10, iconY + 2, 0);
                graphics.pose().scale(0.75F, 0.75F, 1.0F);
                graphics.renderItem(filter.icon(), 0, 0);
                graphics.pose().popPose();
                return;
            }
            graphics.renderItem(filter.icon(), iconX, iconY);
        }
    }
}
