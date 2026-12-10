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
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// 预适配未来 26.1.2 FTB Quests 采用 WidgetLayout 自动排版的工具栏，在弹性占位符前插入「+ 插入组件」按钮。
@Mixin(targets = "dev.ftb.mods.ftbquests.client.gui.MultilineTextEditorScreen$ToolbarPanel", remap = false)
public abstract class MultilineTextEditorToolbarLayoutMixin extends Panel {
    @Unique
    private MultilineTextEditorScreen hpslib$editor;

    protected MultilineTextEditorToolbarLayoutMixin(Panel panel) {
        super(panel);
    }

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
        if (!QuestDescriptionMenuRegistry.hasEntries() || this.hpslib$editor == null) {
            return;
        }
        Component label = Component.translatable("hpslib.ftbquests.editor.insert_component");
        SimpleTextButton button = SimpleTextButton.create(
                this,
                Component.empty(),
                Icons.ADD,
                mouseButton -> QuestDescriptionMenuRegistry.open(
                        this,
                        (QuestDescriptionEditorAccess) this.hpslib$editor
                ),
                label
        );
        button.setSize(16, 16);
        this.add(button);
        // 将按钮插到弹性占位符和取消按钮之前，紧贴原生工具按钮之后
        if (this.widgets.size() >= 3) {
            this.widgets.remove(this.widgets.size() - 1);
            this.widgets.add(this.widgets.size() - 2, button);
        }
    }
}
