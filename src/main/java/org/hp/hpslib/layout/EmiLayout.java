package org.hp.hpslib.layout;

import dev.emi.emi.config.EmiConfig;
import dev.emi.emi.config.SidebarSide;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

// 统一计算 EMI 配方区可用高度，仅应在确认 EMI 已加载的分支中调用。
public final class EmiLayout {
    private static final int SCREEN_MARGIN = 52;
    private static final int RECIPE_AREA_HEADER = 46;
    private static final int BOTTOM_WORKSTATION_HEIGHT = 23;

    private EmiLayout() {
    }

    // 计算当前 GUI 缩放与 EMI 配置下配方区的最大可用高度。
    public static int maxRecipeHeight() {
        int screenHeight = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        int backgroundHeight = Math.min(
                EmiConfig.maximumRecipeScreenHeight,
                screenHeight - SCREEN_MARGIN - EmiConfig.verticalMargin
        );
        int recipeHeight = backgroundHeight - RECIPE_AREA_HEADER;
        if (EmiConfig.workstationLocation == SidebarSide.BOTTOM) {
            recipeHeight -= BOTTOM_WORKSTATION_HEIGHT;
        }
        return Math.max(1, recipeHeight);
    }

    // 按当前 EMI 配方区可用高度将页面高度限制在最小高度与设计高度之间。
    public static int fitHeight(int preferredHeight, int minHeight) {
        if (preferredHeight <= minHeight) {
            return preferredHeight;
        }
        return Mth.clamp(maxRecipeHeight(), minHeight, preferredHeight);
    }

    // 扣除固定区域后计算 EMI 内部滚动视口高度。
    public static int fitViewport(int availableHeight, int fixedHeight, int minViewport, int maxViewport) {
        if (maxViewport <= minViewport) {
            return maxViewport;
        }
        return Mth.clamp(availableHeight - fixedHeight, minViewport, maxViewport);
    }
}
