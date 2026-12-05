package org.hp.hpslib.ftbquests.editor;

import dev.ftb.mods.ftblibrary.client.gui.widget.MultilineTextBox;
import dev.ftb.mods.ftbquests.client.gui.MultilineTextEditorScreen;
import net.minecraft.network.chat.Component;

// 为 FTB Quests 多行任务描述编辑器提供跨附属统一的访问接口（由 HPSlib 条件 Mixin 实现）。
public interface QuestDescriptionEditorAccess {
    // 返回当前任务描述编辑器界面实例。
    MultilineTextEditorScreen hpslib$getScreen();

    // 返回底层多行文本框控件，供公式助手等附属做选区读取与光标区间替换。
    MultilineTextBox hpslib$getTextBox();

    // 复用 FTB Quests 原生的行末插入行为。
    void hpslib$insertAtEndOfLine(String text);

    // 判断当前是否存在不跨行的文本选区。
    boolean hpslib$hasSingleLineSelection();

    // 读取可安全转换的单行选区文本，无合法单行选区时返回空字符串。
    String hpslib$getSelectedText();

    // 按当前 MC 版本安全序列化原版文字组件并写入编辑器（保留单行选区前后文本，JSON 行则追加新行）。
    void hpslib$insertComponent(Component component);
}
