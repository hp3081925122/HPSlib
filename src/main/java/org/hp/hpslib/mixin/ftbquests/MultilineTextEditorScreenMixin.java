package org.hp.hpslib.mixin.ftbquests;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import dev.ftb.mods.ftblibrary.ui.MultilineTextBox;
import dev.ftb.mods.ftblibrary.ui.MultilineTextBox.StringExtents;
import dev.ftb.mods.ftbquests.client.FTBQuestsClient;
import dev.ftb.mods.ftbquests.client.gui.MultilineTextEditorScreen;
import net.minecraft.client.gui.components.Whence;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Component.Serializer;
import org.hp.hpslib.ftbquests.editor.QuestDescriptionEditorAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.gen.Invoker;

// 为 FTB Quests 任务描述编辑器统一实现 QuestDescriptionEditorAccess（1.21.1 NeoForge 实现）。
@Mixin(value = MultilineTextEditorScreen.class, remap = false)
public abstract class MultilineTextEditorScreenMixin implements QuestDescriptionEditorAccess {
    @Shadow
    @Final
    private MultilineTextBox textBox;

    @Override
    public MultilineTextEditorScreen hpslib$getScreen() {
        return (MultilineTextEditorScreen) (Object) this;
    }

    @Override
    public MultilineTextBox hpslib$getTextBox() {
        return this.textBox;
    }

    @Invoker("insertAtEndOfLine")
    @Override
    public abstract void hpslib$insertAtEndOfLine(String text);

    @Override
    public boolean hpslib$hasSingleLineSelection() {
        return this.textBox.hasSelection() && !this.textBox.getSelectedText().contains("\n");
    }

    @Override
    public String hpslib$getSelectedText() {
        return this.hpslib$hasSingleLineSelection() ? this.textBox.getSelectedText() : "";
    }

    @Override
    public void hpslib$insertComponent(Component component) {
        String serialized = Serializer.toJson(component, FTBQuestsClient.holderLookup());
        if (!this.hpslib$hasSingleLineSelection()) {
            this.hpslib$insertAtEndOfLine("\n" + serialized);
            return;
        }

        String editorText = this.textBox.getText();
        StringExtents selection = this.textBox.getSelected();
        int lineStart = editorText.lastIndexOf('\n', selection.start() - 1) + 1;
        int nextLine = editorText.indexOf('\n', selection.end());
        int lineEnd = nextLine < 0 ? editorText.length() : nextLine;
        String line = editorText.substring(lineStart, lineEnd);

        // 已经是 JSON 的行无法仅凭原始字符选区安全定位，改为追加新行。
        if ((line.startsWith("{") || line.startsWith("["))
                && (line.endsWith("}") || line.endsWith("]"))) {
            this.hpslib$insertAtEndOfLine("\n" + serialized);
            return;
        }

        // 使用 Gson 组件数组转义特殊字符并保留该行前后普通文字。
        JsonArray parts = new JsonArray();
        String before = editorText.substring(lineStart, selection.start());
        String after = editorText.substring(selection.end(), lineEnd);
        if (!before.isEmpty()) {
            parts.add(JsonParser.parseString(Serializer.toJson(
                    Component.literal(before),
                    FTBQuestsClient.holderLookup()
            )));
        }
        parts.add(JsonParser.parseString(serialized));
        if (!after.isEmpty()) {
            parts.add(JsonParser.parseString(Serializer.toJson(
                    Component.literal(after),
                    FTBQuestsClient.holderLookup()
            )));
        }

        this.textBox.setSelecting(false);
        this.textBox.seekCursor(Whence.ABSOLUTE, lineStart);
        this.textBox.setSelecting(true);
        this.textBox.seekCursor(Whence.ABSOLUTE, lineEnd);
        this.textBox.insertText(parts.toString());
        this.textBox.setSelecting(false);
        this.textBox.setFocused(true);
    }
}
