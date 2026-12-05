package org.hp.hpslib.ftbquests.editor;

import dev.ftb.mods.ftblibrary.client.gui.screens.AbstractButtonListScreen;
import dev.ftb.mods.ftblibrary.client.gui.widget.Panel;
import dev.ftb.mods.ftblibrary.client.gui.widget.SimpleTextButton;
import dev.ftb.mods.ftblibrary.icon.Icons;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

// 原版按键绑定搜索选择器：支持插入模式多选批量插入与编辑模式单选即时确认（26.1.2 NeoForge 实现）。
public final class KeybindSelectionScreen extends AbstractButtonListScreen {
    private final Panel parentPanel;
    private final String currentKeybind;
    private final Consumer<String> selectionCallback;
    private final boolean multiSelect;
    private final Set<String> selected = new LinkedHashSet<>();
    private final List<KeyMapping> keyMappings;

    private KeybindSelectionScreen(
            Panel parentPanel,
            String currentKeybind,
            boolean multiSelect,
            Consumer<String> selectionCallback
    ) {
        this.parentPanel = parentPanel;
        this.currentKeybind = currentKeybind == null ? "" : currentKeybind;
        this.multiSelect = multiSelect;
        this.selectionCallback = selectionCallback;
        if (!this.currentKeybind.isEmpty()) {
            this.selected.add(this.currentKeybind);
        }
        this.keyMappings = new ArrayList<>();
        for (KeyMapping mapping : Minecraft.getInstance().options.keyMappings) {
            String name = mapping.getName();
            boolean duplicate = false;
            for (KeyMapping existing : this.keyMappings) {
                if (existing.getName().equals(name)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                this.keyMappings.add(mapping);
            }
        }
        if (multiSelect) {
            this.setTitle(Component.translatable("hpslib.ftbquests.editor.keybind.select.multi"));
        } else {
            this.setTitle(Component.translatable("hpslib.ftbquests.editor.keybind.select"));
        }
        this.setHasSearchBox(true);
        this.showBottomPanel(multiSelect);
    }

    // 插入模式：开启多选，勾选后由底部确认按钮批量插入。
    public static void open(Panel parentPanel, String currentKeybind, Consumer<String> selectionCallback) {
        new KeybindSelectionScreen(parentPanel, currentKeybind, true, selectionCallback).openGui();
    }

    // 编辑模式：单选即时确认，避免一次替换成多个按键。
    public static void openSingle(Panel parentPanel, String currentKeybind, Consumer<String> selectionCallback) {
        new KeybindSelectionScreen(parentPanel, currentKeybind, false, selectionCallback).openGui();
    }

    @Override
    public void addButtons(Panel panel) {
        if (this.keyMappings.isEmpty()) {
            panel.add(SimpleTextButton.create(
                    panel,
                    Component.translatable("hpslib.ftbquests.editor.keybind.empty"),
                    Icons.INFO,
                    button -> {
                    }
            ));
            return;
        }

        for (KeyMapping mapping : this.keyMappings) {
            String name = mapping.getName();
            Component translated = Component.translatable(name);
            Component withKey = translated.copy().append(
                    Component.literal(" (" + name + ")").withStyle(ChatFormatting.DARK_GRAY)
            );
            Component label;
            if (multiSelect) {
                String mark = selected.contains(name) ? "[x] " : "[ ] ";
                label = Component.literal(mark).withStyle(ChatFormatting.GREEN).append(withKey);
            } else {
                label = name.equals(this.currentKeybind)
                        ? Component.translatable("hpslib.ftbquests.editor.keybind.selected", withKey)
                        : withKey;
            }
            panel.add(SimpleTextButton.create(
                    panel,
                    label,
                    Icons.CONTROLLER,
                    button -> {
                        if (multiSelect) {
                            if (selected.contains(name)) {
                                selected.remove(name);
                            } else {
                                selected.add(name);
                            }
                            mainPanel.refreshWidgets();
                        } else {
                            this.parentPanel.run();
                            this.selectionCallback.accept(name);
                        }
                    }
            ));
        }
    }

    @Override
    public boolean onInit() {
        int targetWidth = Mth.clamp(420, 176, this.getWindow().getGuiScaledWidth() * 3 / 4);
        int targetHeight = Mth.clamp(
                this.keyMappings.size() * 20 + 50,
                166,
                this.getWindow().getGuiScaledHeight() * 4 / 5
        );
        this.setSize(targetWidth, targetHeight);
        return super.onInit();
    }

    @Override
    public void onBack() {
        this.parentPanel.run();
    }

    @Override
    protected void doCancel() {
        this.parentPanel.run();
    }

    @Override
    protected void doAccept() {
        if (!multiSelect || selected.isEmpty()) {
            this.parentPanel.run();
            return;
        }
        List<String> chosen = new ArrayList<>(selected);
        this.parentPanel.run();
        for (String keybind : chosen) {
            this.selectionCallback.accept(keybind);
        }
    }
}
