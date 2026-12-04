package org.hp.hpjlib.emi;

// 跨附属共享的 EMI 可滚动控件标记接口，由 HPJlib 的 RecipeScreenMixin 统一转发输入事件。
public interface EmiScrollableWidget {
    // 处理滚轮事件；mouseX、mouseY 为 WidgetGroup 局部坐标。
    boolean hpjlib$mouseScrolled(int mouseX, int mouseY, double amount);

    // 处理鼠标拖动事件；即使鼠标离开控件边界仍应转发给正在拖动滑块的控件。
    boolean hpjlib$mouseDragged(int mouseX, int mouseY, int button, double dragX, double dragY);

    // 处理鼠标释放事件，用于清理滑块拖动状态。
    boolean hpjlib$mouseReleased(int mouseX, int mouseY, int button);
}
