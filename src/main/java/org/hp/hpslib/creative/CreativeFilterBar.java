package org.hp.hpslib.creative;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.CreativeTabsScreenPage;
import org.hp.hpslib.Hpslib;
import org.hp.hpslib.creative.HpsCreativeTabFilters.Filter;

/** 按钮和筛选状态随界面一起释放，不在全局保存屏幕或玩家物品。 */
@EventBusSubscriber(modid = Hpslib.MOD_ID, value = Dist.CLIENT)
public final class CreativeFilterBar {
    private static final Identifier TAB = Identifier.withDefaultNamespace("advancements/tab_left_middle");
    private static final Identifier SELECTED_TAB = Identifier.withDefaultNamespace("advancements/tab_left_middle_selected");
    // 原版侧标签有四列像素与容器边框衔接，这部分不占用容器内的点击区域。
    private static final int WIDTH = 28, HEIGHT = 28, SPRITE_WIDTH = 32, STEP = HEIGHT + 1, TOP = 16;
    private final CreativeModeInventoryScreen screen;
    private final List<FilterButton> buttons = new ArrayList<>();
    private List<Rect2i> bounds = List.of();
    private CreativeModeTab tab;
    private CreativeTabsScreenPage page;
    private Collection<ItemStack> tabContents;
    private List<ItemStack> unfiltered = List.of();
    private Filter selected;
    private int filteredSize;
    private int capturedButton = -1;

    private CreativeFilterBar(CreativeModeInventoryScreen screen) {
        this.screen = screen;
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
            button.mouseClicked(event.getMouseButtonEvent(), event.isDoubleClick());
            event.setCanceled(true);
            return;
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
        boolean rebuilt = selected != null && (screen.getMenu().items.size() != filteredSize
                || tab.getDisplayItems() != tabContents);
        if (tab == current && page == currentPage && !rebuilt) return;
        // NeoForge 翻页箭头只切换页签栏，不会同时切换物品列表。
        if (tab == current && selected != null && !rebuilt) replaceItems(unfiltered);
        selected = null;
        unfiltered = List.of();
        tabContents = null;
        tab = current;
        page = currentPage;
        List<Filter> filters = HpsCreativeTabFilters.filtersFor(tab);
        if (!filters.isEmpty() && !page.getVisibleTabs().contains(tab)) filters = List.of();
        int rows = Math.max(1, (screen.getImageHeight() - TOP) / STEP);
        List<Rect2i> visible = new ArrayList<>();
        for (int i = 0; i < buttons.size(); i++) {
            FilterButton button = buttons.get(i);
            int x = screen.getLeftPos() - WIDTH - (i / rows) * SPRITE_WIDTH;
            int y = screen.getTopPos() + TOP + (i % rows) * STEP;
            button.visible = button.active = i < filters.size() && x >= 0 && y >= 0 && y + HEIGHT <= screen.height;
            if (!button.visible) {
                button.filter = null;
                button.icon = ItemStack.EMPTY;
                if (screen.getFocused() == button) screen.setFocused(null);
                continue;
            }
            button.setX(x);
            button.setY(y);
            button.filter = filters.get(i);
            button.icon = button.filter.createIcon();
            button.setMessage(button.filter.label());
            visible.add(new Rect2i(x, y, WIDTH, HEIGHT));
        }
        bounds = List.copyOf(visible);
    }

    private void toggle(Filter filter) {
        if (filter == null || tab != CreativeModeInventoryScreen.selectedTab || page != screen.getCurrentPage()) return;
        if (filter == selected) {
            replaceItems(unfiltered);
            unfiltered = List.of();
            tabContents = null;
            selected = null;
        } else {
            if (selected == null) {
                // 首次点击才保存当前页的实际顺序，保留其他模组在本页增加的变体。
                unfiltered = List.copyOf(screen.getMenu().items);
                tabContents = tab.getDisplayItems();
            }
            List<ItemStack> matches = unfiltered.stream().filter(filter.matches()).toList();
            replaceItems(matches);
            filteredSize = matches.size();
            selected = filter;
        }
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
        private ItemStack icon = ItemStack.EMPTY;

        FilterButton(CreativeFilterBar bar) {
            super(0, 0, WIDTH, HEIGHT, Component.empty());
            this.bar = bar;
        }

        @Override
        public void onPress(InputWithModifiers input) {
            bar.toggle(filter);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            if (filter == null || icon.isEmpty()) return;
            boolean selected = filter == bar.selected;
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, selected ? SELECTED_TAB : TAB, getX(), getY(), SPRITE_WIDTH, HEIGHT);
            int iconX = getX() + (selected ? 6 : 8);
            int iconY = getY() + 6;
            if (isFocused()) graphics.outline(iconX - 1, iconY - 1, 18, 18, 0xFFFFFFFF);
            graphics.item(icon, iconX, iconY);
        }
    }
}
