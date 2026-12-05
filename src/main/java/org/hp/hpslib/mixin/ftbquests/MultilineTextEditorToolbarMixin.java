package org.hp.hpslib.mixin.ftbquests;

import dev.ftb.mods.ftblibrary.client.gui.widget.Panel;
import dev.ftb.mods.ftblibrary.client.gui.widget.SimpleTextButton;
import dev.ftb.mods.ftblibrary.icon.Icons;
import dev.ftb.mods.ftbquests.client.gui.MultilineTextEditorScreen;
import net.minecraft.network.chat.Component;
import org.hp.hpslib.ftbquests.editor.QuestDescriptionEditorAccess;
import org.hp.hpslib.ftbquests.editor.QuestDescriptionMenuRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// 在 FTB Quests 任务描述编辑器工具栏注入全局唯一的「+ 插入组件」按钮（26.1.2 坐标：按钮 x=229，撤销按钮 x=239->255）。
@Mixin(targets = "dev.ftb.mods.ftbquests.client.gui.MultilineTextEditorScreen$ToolbarPanel", remap = false)
public abstract class MultilineTextEditorToolbarMixin {
    @Unique
    private MultilineTextEditorScreen hpslib$editor;

    @Unique
    private SimpleTextButton hpslib$componentButton;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void hpslib$captureEditor(
            MultilineTextEditorScreen outerPanel,
            Panel parent,
            CallbackInfo callbackInfo
    ) {
        this.hpslib$editor = outerPanel;
    }

    @Inject(method = "addWidgets", at = @At("TAIL"))
    private void hpslib$addComponentButton(CallbackInfo callbackInfo) {
        if (!QuestDescriptionMenuRegistry.hasEntries()) {
            this.hpslib$componentButton = null;
            return;
        }
        Panel panel = (Panel) (Object) this;
        Component label = Component.translatable("hpslib.ftbquests.editor.insert_component");
        this.hpslib$componentButton = SimpleTextButton.create(
                panel,
                label,
                Icons.ADD,
                mouseButton -> QuestDescriptionMenuRegistry.open(
                        panel,
                        (QuestDescriptionEditorAccess) this.hpslib$editor
                ),
                label
        );
        panel.add(this.hpslib$componentButton);
    }

    @Inject(method = "alignWidgets", at = @At("TAIL"))
    private void hpslib$alignComponentButton(CallbackInfo callbackInfo) {
        if (this.hpslib$componentButton != null) {
            this.hpslib$componentButton.setPosAndSize(229, 1, 16, 16);
        }
    }

    @ModifyConstant(method = "alignWidgets", constant = @Constant(intValue = 239))
    private int hpslib$moveUndoButton(int originalX) {
        return this.hpslib$componentButton != null ? originalX + 16 : originalX;
    }
}
