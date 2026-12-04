package org.hp.hpjlib.mixin.emi;

import dev.emi.emi.api.widget.Bounds;
import dev.emi.emi.api.widget.Widget;
import dev.emi.emi.screen.RecipeScreen;
import dev.emi.emi.screen.WidgetGroup;
import org.hp.hpjlib.emi.EmiScrollableWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

// 统一将 EMI 配方页面的点击、滚轮、拖拽与释放事件转发给实现了 EmiScrollableWidget 的滚动控件。
@Mixin(value = RecipeScreen.class, remap = false)
public abstract class RecipeScreenMixin {
    @Shadow
    private List<WidgetGroup> currentPage;

    @Inject(method = {"mouseClicked", "m_6375_"}, at = @At("HEAD"), cancellable = true)
    private void hpjlib$clickScrollableWidgets(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (currentPage == null) {
            return;
        }
        int screenX = (int) mouseX;
        int screenY = (int) mouseY;
        for (WidgetGroup group : currentPage) {
            if (!new Bounds(group.x(), group.y(), group.getWidth(), group.getHeight()).contains(screenX, screenY)) {
                continue;
            }
            int localX = screenX - group.x();
            int localY = screenY - group.y();
            for (Widget widget : group.widgets) {
                if (widget instanceof EmiScrollableWidget
                        && widget.getBounds().contains(localX, localY)
                        && widget.mouseClicked(localX, localY, button)) {
                    cir.setReturnValue(true);
                    return;
                }
            }
        }
    }

    @Inject(method = {"mouseScrolled", "m_6050_"}, at = @At("HEAD"), cancellable = true)
    private void hpjlib$scrollScrollableWidgets(double mouseX, double mouseY, double amount, CallbackInfoReturnable<Boolean> cir) {
        if (currentPage == null) {
            return;
        }
        int screenX = (int) mouseX;
        int screenY = (int) mouseY;
        for (WidgetGroup group : currentPage) {
            if (!new Bounds(group.x(), group.y(), group.getWidth(), group.getHeight()).contains(screenX, screenY)) {
                continue;
            }
            int localX = screenX - group.x();
            int localY = screenY - group.y();
            for (Widget widget : group.widgets) {
                if (widget instanceof EmiScrollableWidget scrollable
                        && scrollable.hpjlib$mouseScrolled(localX, localY, amount)) {
                    cir.setReturnValue(true);
                    return;
                }
            }
        }
    }

    @Inject(method = {"mouseDragged", "m_7979_"}, at = @At("HEAD"), cancellable = true)
    private void hpjlib$dragScrollableWidgets(double mouseX, double mouseY, int button, double dragX, double dragY, CallbackInfoReturnable<Boolean> cir) {
        if (currentPage == null) {
            return;
        }
        int screenX = (int) mouseX;
        int screenY = (int) mouseY;
        for (WidgetGroup group : currentPage) {
            int localX = screenX - group.x();
            int localY = screenY - group.y();
            for (Widget widget : group.widgets) {
                if (widget instanceof EmiScrollableWidget scrollable
                        && scrollable.hpjlib$mouseDragged(localX, localY, button, dragX, dragY)) {
                    cir.setReturnValue(true);
                    return;
                }
            }
        }
    }

    @Inject(method = {"mouseReleased", "m_6348_"}, at = @At("HEAD"), cancellable = true)
    private void hpjlib$releaseScrollableWidgets(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (currentPage == null) {
            return;
        }
        int screenX = (int) mouseX;
        int screenY = (int) mouseY;
        for (WidgetGroup group : currentPage) {
            int localX = screenX - group.x();
            int localY = screenY - group.y();
            for (Widget widget : group.widgets) {
                if (widget instanceof EmiScrollableWidget scrollable
                        && scrollable.hpjlib$mouseReleased(localX, localY, button)) {
                    cir.setReturnValue(true);
                    return;
                }
            }
        }
    }
}
