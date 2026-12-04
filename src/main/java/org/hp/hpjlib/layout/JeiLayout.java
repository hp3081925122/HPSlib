package org.hp.hpjlib.layout;

import mezz.jei.common.Internal;
import mezz.jei.common.config.IClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

import java.lang.reflect.Method;

// 统一计算 JEI 配方区可用高度，屏蔽不同版本 JEI 客户端配置内部接口差异。
public final class JeiLayout {
    public static final int DEFAULT_MIN_RECIPE_HEIGHT = 127;
    public static final int STANDARD_SLOT_SIZE = 18;
    public static final int SCROLL_GRID_SCROLLBAR_EXTRA_WIDTH = 16;

    private static final int SCREEN_MARGIN = 58;
    private static final int CENTER_SEARCH_BAR_SCREEN_MARGIN = 76;
    private static final int RECIPE_AREA_HEADER = 40;
    private static final int RECIPE_BORDER = 8;
    private static final int FALLBACK_MIN_GUI_HEIGHT = 175;
    private static final int FALLBACK_MAX_GUI_HEIGHT = 350;

    private JeiLayout() {
    }

    // 计算当前 GUI 缩放下 JEI 单条配方的最大可用高度。
    public static int maxRecipeHeight() {
        int scaledHeight = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        IClientConfig config = resolveClientConfig();
        int screenMargin = isCenterSearchBarEnabled(config) ? CENTER_SEARCH_BAR_SCREEN_MARGIN : SCREEN_MARGIN;
        int minGuiHeight = resolveMinGuiHeight();
        int maxGuiHeight = resolveMaxGuiHeight(config);
        int guiHeight = scaledHeight - screenMargin;
        guiHeight = Math.min(Math.max(guiHeight, minGuiHeight), maxGuiHeight);
        return Math.max(1, guiHeight - RECIPE_AREA_HEADER - RECIPE_BORDER);
    }

    // 按当前配方区可用高度将页面高度限制在最小高度与设计高度之间。
    public static int fitHeight(int preferredHeight, int minHeight) {
        if (preferredHeight <= minHeight) {
            return preferredHeight;
        }
        return Mth.clamp(maxRecipeHeight(), minHeight, preferredHeight);
    }

    // 扣除固定头部与边距后计算内部滚动视口高度。
    public static int fitViewport(int availableHeight, int fixedHeight, int minViewport, int maxViewport) {
        if (maxViewport <= minViewport) {
            return maxViewport;
        }
        return Mth.clamp(availableHeight - fixedHeight, minViewport, maxViewport);
    }

    // 计算带滚动网格的页面在当前缩放下可展示的最大可见行数（默认 18 像素行高）。
    public static int fitGridRows(int heightWithoutRows, int maxRows) {
        return fitGridRows(heightWithoutRows, maxRows, STANDARD_SLOT_SIZE);
    }

    // 计算带滚动网格的页面在当前缩放下可展示的最大可见行数。
    public static int fitGridRows(int heightWithoutRows, int maxRows, int slotSize) {
        if (maxRows <= 1 || slotSize <= 0) {
            return Math.max(1, maxRows);
        }
        int maxHeight = heightWithoutRows + maxRows * slotSize;
        int minHeight = heightWithoutRows + slotSize;
        int fitted = fitHeight(maxHeight, minHeight);
        return Math.max(1, (fitted - heightWithoutRows) / slotSize);
    }

    // 返回 JEI addScrollGridWidget 的精确占用宽度。
    public static int scrollGridWidth(int columns) {
        return Math.max(0, columns) * STANDARD_SLOT_SIZE + SCROLL_GRID_SCROLLBAR_EXTRA_WIDTH;
    }

    // 返回 JEI addScrollGridWidget 的精确占用高度。
    public static int scrollGridHeight(int visibleRows) {
        return Math.max(0, visibleRows) * STANDARD_SLOT_SIZE;
    }

    // 优先调用 JEI 19.70+ 接口，必要时回退旧版 getJeiClientConfigs 以兼容老版 JEI 19。
    private static IClientConfig resolveClientConfig() {
        try {
            return Internal.getClientConfigs().getClientConfig();
        } catch (LinkageError | RuntimeException primaryError) {
            try {
                Method legacyMethod = Internal.class.getMethod("getJeiClientConfigs");
                Object configs = legacyMethod.invoke(null);
                if (configs != null) {
                    Method getter = configs.getClass().getMethod("getClientConfig");
                    Object result = getter.invoke(configs);
                    if (result instanceof IClientConfig clientConfig) {
                        return clientConfig;
                    }
                }
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                return null;
            }
            return null;
        }
    }

    private static boolean isCenterSearchBarEnabled(IClientConfig config) {
        if (config == null) {
            return false;
        }
        try {
            return config.searchBarPosition().get().isCentered();
        } catch (LinkageError | RuntimeException primaryError) {
            try {
                Method legacy = config.getClass().getMethod("isCenterSearchBarEnabled");
                Object value = legacy.invoke(config);
                return Boolean.TRUE.equals(value);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                return false;
            }
        }
    }

    private static int resolveMinGuiHeight() {
        try {
            return IClientConfig.minRecipeGuiHeight;
        } catch (LinkageError ignored) {
            return FALLBACK_MIN_GUI_HEIGHT;
        }
    }

    private static int resolveMaxGuiHeight(IClientConfig config) {
        if (config == null) {
            return FALLBACK_MAX_GUI_HEIGHT;
        }
        try {
            return config.maxRecipeGuiHeight().get();
        } catch (LinkageError | RuntimeException primaryError) {
            try {
                Method legacy = config.getClass().getMethod("getMaxRecipeGuiHeight");
                Object value = legacy.invoke(config);
                if (value instanceof Integer height) {
                    return height;
                }
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                return FALLBACK_MAX_GUI_HEIGHT;
            }
            return FALLBACK_MAX_GUI_HEIGHT;
        }
    }
}
