package org.hp.hpslib.layout;

import mezz.jei.common.Internal;
import mezz.jei.common.config.IClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

// 统一计算 JEI 配方区可用高度，通过一次性缓存探测屏蔽各代 JEI 客户端配置内部接口差异。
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

    // 搜索栏配置读取模式：0=未探测，1=searchBarPosition().get().isCentered()，2=centerSearchBarEnabled().get()，3=isCenterSearchBarEnabled()，-1=不可用。
    private static volatile boolean internalProbed;
    private static volatile Method internalConfigsGetter;
    private static volatile Method clientConfigGetter;

    private static volatile boolean configMethodsProbed;
    private static volatile int searchBarMode;
    private static volatile Method searchBarGetter;
    private static volatile Method isCenteredMethod;
    private static volatile Method maxHeightGetter;
    private static volatile boolean maxHeightIsConfigValue;
    private static volatile Method configValueGetMethod;

    private JeiLayout() {
    }

    // 计算当前 GUI 缩放下 JEI 单条配方的最大可用高度。
    public static int maxRecipeHeight() {
        int scaledHeight = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        Object config = resolveClientConfig();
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

    // 兼容新版 Internal.getClientConfigs() 与旧版 Internal.getJeiClientConfigs()，探测结果只解析一次。
    private static Object resolveClientConfig() {
        try {
            if (!internalProbed) {
                Method getter = findPublicMethod(Internal.class, "getClientConfigs");
                if (getter == null) {
                    getter = findPublicMethod(Internal.class, "getJeiClientConfigs");
                }
                internalConfigsGetter = getter;
                internalProbed = true;
            }
            Method getter = internalConfigsGetter;
            if (getter == null) {
                return null;
            }
            Object configs = getter.invoke(null);
            if (configs == null) {
                return null;
            }
            Method cfgGetter = clientConfigGetter;
            if (cfgGetter == null) {
                cfgGetter = findPublicMethod(configs.getClass(), "getClientConfig");
                clientConfigGetter = cfgGetter;
            }
            return cfgGetter == null ? null : cfgGetter.invoke(configs);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            return null;
        }
    }

    private static void ensureConfigMethods(Object config) {
        if (configMethodsProbed || config == null) {
            return;
        }
        Class<?> type = config.getClass();
        Method searchMethod = findPublicMethod(type, "searchBarPosition");
        if (searchMethod != null) {
            searchBarGetter = searchMethod;
            searchBarMode = 1;
        } else if ((searchMethod = findPublicMethod(type, "centerSearchBarEnabled")) != null) {
            searchBarGetter = searchMethod;
            searchBarMode = 2;
        } else if ((searchMethod = findPublicMethod(type, "isCenterSearchBarEnabled")) != null) {
            searchBarGetter = searchMethod;
            searchBarMode = 3;
        } else {
            searchBarMode = -1;
        }

        Method heightMethod = findPublicMethod(type, "maxRecipeGuiHeight");
        if (heightMethod != null) {
            maxHeightGetter = heightMethod;
            maxHeightIsConfigValue = true;
        } else {
            maxHeightGetter = findPublicMethod(type, "getMaxRecipeGuiHeight");
            maxHeightIsConfigValue = false;
        }
        configMethodsProbed = true;
    }

    private static boolean isCenterSearchBarEnabled(Object config) {
        if (config == null) {
            return false;
        }
        ensureConfigMethods(config);
        Method getter = searchBarGetter;
        int mode = searchBarMode;
        if (getter == null || mode <= 0) {
            return false;
        }
        try {
            Object raw = getter.invoke(config);
            if (mode == 3) {
                return Boolean.TRUE.equals(raw);
            }
            Object value = unwrapConfigValue(raw);
            if (value == null) {
                return false;
            }
            if (mode == 2) {
                return Boolean.TRUE.equals(value);
            }
            Method centered = isCenteredMethod;
            if (centered == null) {
                centered = findPublicMethod(value.getClass(), "isCentered");
                isCenteredMethod = centered;
            }
            return centered != null && Boolean.TRUE.equals(centered.invoke(value));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            return false;
        }
    }

    private static int resolveMinGuiHeight() {
        try {
            return IClientConfig.minRecipeGuiHeight;
        } catch (LinkageError ignored) {
            return FALLBACK_MIN_GUI_HEIGHT;
        }
    }

    private static int resolveMaxGuiHeight(Object config) {
        if (config == null) {
            return FALLBACK_MAX_GUI_HEIGHT;
        }
        ensureConfigMethods(config);
        Method getter = maxHeightGetter;
        if (getter == null) {
            return FALLBACK_MAX_GUI_HEIGHT;
        }
        try {
            Object raw = getter.invoke(config);
            Object value = maxHeightIsConfigValue ? unwrapConfigValue(raw) : raw;
            if (value instanceof Number number) {
                return number.intValue();
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            return FALLBACK_MAX_GUI_HEIGHT;
        }
        return FALLBACK_MAX_GUI_HEIGHT;
    }

    private static Object unwrapConfigValue(Object configValue) throws ReflectiveOperationException {
        if (configValue == null) {
            return null;
        }
        Method getMethod = configValueGetMethod;
        if (getMethod == null || !getMethod.getDeclaringClass().isInstance(configValue)) {
            getMethod = findPublicMethod(configValue.getClass(), "get");
            configValueGetMethod = getMethod;
        }
        return getMethod == null ? null : getMethod.invoke(configValue);
    }

    // 沿公开接口与公开父类查找无参公开方法，避免在包私有实现类上触发 IllegalAccessException。
    private static Method findPublicMethod(Class<?> type, String name) {
        if (type == null) {
            return null;
        }
        if (Modifier.isPublic(type.getModifiers())) {
            try {
                Method direct = type.getMethod(name);
                if (Modifier.isPublic(direct.getDeclaringClass().getModifiers())) {
                    return direct;
                }
            } catch (NoSuchMethodException ignored) {
                // 继续向上沿接口与父类查找。
            }
        }
        for (Class<?> iface : type.getInterfaces()) {
            Method found = findPublicMethod(iface, name);
            if (found != null) {
                return found;
            }
        }
        return findPublicMethod(type.getSuperclass(), name);
    }
}
