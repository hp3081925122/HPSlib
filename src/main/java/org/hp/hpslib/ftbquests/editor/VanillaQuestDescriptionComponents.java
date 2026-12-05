package org.hp.hpslib.ftbquests.editor;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.ftb.mods.ftblibrary.client.config.EditableConfigGroup;
import dev.ftb.mods.ftblibrary.client.config.editable.EditableItemStack;
import dev.ftb.mods.ftblibrary.client.config.gui.EditConfigScreen;
import dev.ftb.mods.ftblibrary.client.config.gui.resource.SelectItemStackScreen;
import dev.ftb.mods.ftblibrary.client.gui.widget.ContextMenuItem;
import dev.ftb.mods.ftblibrary.client.gui.widget.Panel;
import dev.ftb.mods.ftblibrary.client.util.ImageComponent;
import dev.ftb.mods.ftblibrary.client.util.ImageComponent.ImageAlign;
import dev.ftb.mods.ftblibrary.icon.Icons;
import dev.ftb.mods.ftblibrary.util.NameMap;
import dev.ftb.mods.ftbquests.client.ClientQuestFile;
import dev.ftb.mods.ftbquests.client.FTBQuestsClient;
import dev.ftb.mods.ftbquests.client.config.EditableQuestObject;
import dev.ftb.mods.ftbquests.client.gui.MultilineTextEditorScreen;
import dev.ftb.mods.ftbquests.client.gui.SelectQuestObjectScreen;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.QuestObjectBase;
import dev.ftb.mods.ftbquests.quest.QuestObjectType;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

// 提供 FTB Quests 与原版 Minecraft 本身自带支持的任务描述组件（不含任何第三方专属自定义格式），
// 在统一「+ 插入组件」菜单开启时自动注入三个标准分组，并提供已有原版组件的二次编辑入口（26.1.2 NeoForge 实现）。
public final class VanillaQuestDescriptionComponents {
    private static final Identifier DEFAULT_FONT = Minecraft.DEFAULT_FONT;
    private static final Pattern NON_EMPTY = Pattern.compile(".+");
    private static final Pattern NO_BRACES = Pattern.compile("[^{}]*");
    private static final Pattern WEB_URL = Pattern.compile("https?://[^\\s{}]+");
    private static final Pattern COMMAND = Pattern.compile("/.+");
    private static final Pattern TECHNICAL_KEY = Pattern.compile("[^\\s{}]+");

    private VanillaQuestDescriptionComponents() {
    }

    // 收集导航与交互分组中的原版自带组件。
    static void collectNavigationItems(Panel parent, QuestDescriptionEditorAccess editor, List<ContextMenuItem> items) {
        items.add(new ContextMenuItem(
                Component.translatable("hpslib.ftbquests.editor.component.web_link"),
                Icons.GLOBE,
                button -> openTextComponentConfig(parent, editor, TextAction.WEB_LINK)
        ));
        items.add(new ContextMenuItem(
                Component.translatable("hpslib.ftbquests.editor.component.quest_page"),
                Icons.BOOK,
                button -> selectQuestPage(parent, editor)
        ));
        items.add(new ContextMenuItem(
                Component.translatable("hpslib.ftbquests.editor.component.copy"),
                Icons.NOTES,
                button -> openTextComponentConfig(parent, editor, TextAction.COPY)
        ));
        items.add(new ContextMenuItem(
                Component.translatable("hpslib.ftbquests.editor.component.command"),
                Icons.CONTROLLER,
                button -> openTextComponentConfig(parent, editor, TextAction.COMMAND)
        ).setYesNoText(Component.translatable("hpslib.ftbquests.editor.component.command.warning")));
    }

    // 收集媒体与物品分组中的原版自带组件（FTB 原生网络图片 + 原版物品悬停）。
    static void collectMediaItems(Panel parent, QuestDescriptionEditorAccess editor, List<ContextMenuItem> items) {
        items.add(new ContextMenuItem(
                Component.translatable("hpslib.ftbquests.editor.component.remote_image"),
                Icons.GLOBE,
                button -> openRemoteImageConfig(parent, editor)
        ));
        items.add(new ContextMenuItem(
                Component.translatable("hpslib.ftbquests.editor.component.item_hover"),
                Icons.INFO,
                button -> selectItemHover(parent, editor)
        ));
    }

    // 收集文字组件分组中的原版自带组件。
    static void collectTextItems(Panel parent, QuestDescriptionEditorAccess editor, List<ContextMenuItem> items) {
        items.add(new ContextMenuItem(
                Component.translatable("hpslib.ftbquests.editor.component.hover_text"),
                Icons.CHAT,
                button -> openTextComponentConfig(parent, editor, TextAction.HOVER_TEXT)
        ));
        items.add(new ContextMenuItem(
                Component.translatable("hpslib.ftbquests.editor.component.font"),
                Icons.FEATHER,
                button -> openTextComponentConfig(parent, editor, TextAction.FONT)
        ));
        items.add(new ContextMenuItem(
                Component.translatable("hpslib.ftbquests.editor.component.translation"),
                Icons.MAP,
                button -> openTextComponentConfig(parent, editor, TextAction.TRANSLATION)
        ));
        items.add(new ContextMenuItem(
                Component.translatable("hpslib.ftbquests.editor.component.keybind"),
                Icons.CONTROLLER,
                button -> KeybindSelectionScreen.open(parent, null, keybind -> {
                    if (keybind != null) {
                        editor.hpslib$insertComponent(
                                Component.translatableWithFallback(keybind, keybind)
                                        .append(Component.literal(": "))
                                        .append(Component.keybind(keybind))
                        );
                    }
                })
        ));
        items.add(new ContextMenuItem(
                Component.translatable("hpslib.ftbquests.editor.component.obfuscated"),
                Icons.NOTES,
                button -> openTextComponentConfig(parent, editor, TextAction.OBFUSCATED)
        ));
    }

    // 扫描当前客户端资源包中可供文字组件使用的全部字体定义。
    public static List<Identifier> getAvailableFonts() {
        Set<Identifier> fonts = new LinkedHashSet<>();
        fonts.add(DEFAULT_FONT);
        Minecraft.getInstance().getResourceManager()
                .listResources("font", location -> location.getPath().endsWith(".json")
                        && !location.getPath().startsWith("font/include/"))
                .keySet()
                .stream()
                .map(location -> Identifier.fromNamespaceAndPath(
                        location.getNamespace(),
                        location.getPath().substring("font/".length(), location.getPath().length() - ".json".length())
                ))
                .sorted(Comparator.comparing(Identifier::toString))
                .forEach(fonts::add);
        return new ArrayList<>(fonts);
    }

    // 识别原版 JSON 描述组件并打开与新建时一致的配置界面进行二次编辑。
    public static boolean edit(Panel parent, String rawText, Consumer<String> save) {
        JsonObject json;
        Component component;
        try {
            JsonElement element = JsonParser.parseString(rawText);
            if (!element.isJsonObject()) {
                return false;
            }
            json = element.getAsJsonObject();
            component = ComponentSerialization.CODEC.parse(
                    FTBQuestsClient.holderLookup().createSerializationContext(JsonOps.INSTANCE),
                    element
            ).result().orElse(null);
        } catch (RuntimeException exception) {
            return false;
        }
        if (component == null) {
            return false;
        }

        Consumer<Component> componentSave = edited -> ComponentSerialization.CODEC.encodeStart(
                FTBQuestsClient.holderLookup().createSerializationContext(JsonOps.INSTANCE),
                edited
        ).result().ifPresent(serialized -> save.accept(serialized.toString()));

        if (component.getContents() instanceof TranslatableContents translatableContents
                && component.getSiblings().size() == 2
                && ": ".equals(component.getSiblings().get(0).getString())
                && component.getSiblings().get(1).getContents() instanceof KeybindContents keybindContents
                && translatableContents.getKey().equals(keybindContents.getName())) {
            KeybindSelectionScreen.openSingle(parent, keybindContents.getName(), selectedKeybind -> {
                if (selectedKeybind != null) {
                    componentSave.accept(
                            Component.translatableWithFallback(selectedKeybind, selectedKeybind)
                                    .append(Component.literal(": "))
                                    .append(Component.keybind(selectedKeybind))
                    );
                }
            });
            return true;
        }

        if (!component.getSiblings().isEmpty()) {
            return false;
        }

        Style style = component.getStyle();
        ClickEvent clickEvent = style.getClickEvent();
        if (clickEvent != null) {
            TextAction action = switch (clickEvent) {
                case ClickEvent.OpenUrl ignored -> TextAction.WEB_LINK;
                case ClickEvent.CopyToClipboard ignored -> TextAction.COPY;
                case ClickEvent.RunCommand ignored -> TextAction.COMMAND;
                default -> null;
            };
            if (action != null) {
                String actionValue = switch (clickEvent) {
                    case ClickEvent.OpenUrl openUrl -> openUrl.uri().toString();
                    case ClickEvent.CopyToClipboard copy -> copy.value();
                    case ClickEvent.RunCommand command -> command.command();
                    default -> "";
                };
                openTextComponentConfig(
                        parent,
                        action,
                        component.getString(),
                        actionValue,
                        DEFAULT_FONT,
                        componentSave
                );
                return true;
            }
            if (clickEvent instanceof ClickEvent.Custom custom
                    && custom.id().equals(MultilineTextEditorScreen.QUEST_LINK_ACTION)) {
                CompoundTag payload = custom.payload().flatMap(tag -> tag.asCompound()).orElse(null);
                if (payload != null) {
                    Quest quest = QuestObjectBase.parseHexId(payload.getStringOr("quest_id", "0"))
                            .map(ClientQuestFile.getInstance()::getQuest)
                            .orElse(null);
                    int page = payload.getIntOr("page", 1);
                    if (quest != null && page >= 1) {
                        openQuestPageConfig(parent, quest, component.getString(), page, componentSave);
                        return true;
                    }
                }
            }
            return false;
        }

        HoverEvent hoverEvent = style.getHoverEvent();
        if (hoverEvent != null) {
            if (hoverEvent instanceof HoverEvent.ShowText showText) {
                openTextComponentConfig(
                        parent,
                        TextAction.HOVER_TEXT,
                        component.getString(),
                        showText.value().getString(),
                        DEFAULT_FONT,
                        componentSave
                );
                return true;
            }
            if (hoverEvent instanceof HoverEvent.ShowItem showItem) {
                openItemHoverConfig(parent, showItem.item().create(), component.getString(), componentSave);
                return true;
            }
            return false;
        }

        if (component.getContents() instanceof TranslatableContents contents) {
            openTextComponentConfig(
                    parent,
                    TextAction.TRANSLATION,
                    contents.getFallback() == null ? component.getString() : contents.getFallback(),
                    contents.getKey(),
                    DEFAULT_FONT,
                    componentSave
            );
            return true;
        }
        if (component.getContents() instanceof KeybindContents contents) {
            KeybindSelectionScreen.openSingle(parent, contents.getName(), keybind -> {
                if (keybind != null) {
                    componentSave.accept(
                            Component.translatableWithFallback(keybind, keybind)
                                    .append(Component.literal(": "))
                                    .append(Component.keybind(keybind))
                    );
                }
            });
            return true;
        }
        if (json.has("font")) {
            openTextComponentConfig(
                    parent,
                    TextAction.FONT,
                    component.getString(),
                    "",
                    style.getFont() instanceof FontDescription.Resource resource ? resource.id() : DEFAULT_FONT,
                    componentSave
            );
            return true;
        }
        if (style.isObfuscated()) {
            openTextComponentConfig(
                    parent,
                    TextAction.OBFUSCATED,
                    component.getString(),
                    "",
                    DEFAULT_FONT,
                    componentSave
            );
            return true;
        }
        return false;
    }

    // 编辑已有的 FTB 原生网络图片标记。
    public static void editRemoteImage(
            Panel parent,
            ImageComponent component,
            String hoverText,
            Consumer<String> save
    ) {
        openRemoteImageConfig(
                parent,
                component.imageStr(),
                component.getWidth(),
                component.getHeight(),
                component.getAlign(),
                component.isFit(),
                hoverText,
                save
        );
    }

    private static void openTextComponentConfig(
            Panel parent,
            QuestDescriptionEditorAccess editor,
            TextAction action
    ) {
        String selectedText = editor.hpslib$getSelectedText();
        String displayText = selectedText.isBlank()
                ? Component.translatable(action.defaultTextKey).getString()
                : selectedText;
        String actionValue = switch (action) {
            case HOVER_TEXT -> Component.translatable("hpslib.ftbquests.editor.default.hover_content").getString();
            case COPY -> Component.translatable("hpslib.ftbquests.editor.default.copy_value").getString();
            default -> action.defaultValue;
        };
        openTextComponentConfig(parent, action, displayText, actionValue, DEFAULT_FONT, editor::hpslib$insertComponent);
    }

    private static void openTextComponentConfig(
            Panel parent,
            TextAction action,
            String initialDisplayText,
            String initialActionValue,
            Identifier initialFont,
            Consumer<Component> save
    ) {
        String[] displayText = {initialDisplayText};
        String[] actionValue = {initialActionValue};
        Identifier[] font = {initialFont};

        EditableConfigGroup group = new EditableConfigGroup("hpslib", accepted -> {
            if (accepted) {
                Component component = switch (action) {
                    case WEB_LINK -> Component.literal(displayText[0]).withStyle(Style.EMPTY
                            .withColor(ChatFormatting.AQUA)
                            .withUnderlined(true)
                            .withClickEvent(new ClickEvent.OpenUrl(URI.create(actionValue[0]))));
                    case HOVER_TEXT -> Component.literal(displayText[0]).withStyle(Style.EMPTY
                            .withHoverEvent(new HoverEvent.ShowText(Component.literal(actionValue[0]))));
                    case COPY -> Component.literal(displayText[0]).withStyle(Style.EMPTY
                            .withColor(ChatFormatting.AQUA)
                            .withUnderlined(true)
                            .withClickEvent(new ClickEvent.CopyToClipboard(actionValue[0])));
                    case FONT -> Component.literal(displayText[0]).withStyle(style -> style.withFont(new FontDescription.Resource(font[0])));
                    case TRANSLATION -> Component.translatableWithFallback(actionValue[0], displayText[0]);
                    case COMMAND -> Component.literal(displayText[0]).withStyle(Style.EMPTY
                            .withColor(ChatFormatting.GOLD)
                            .withUnderlined(true)
                            .withClickEvent(new ClickEvent.RunCommand(actionValue[0])));
                    case OBFUSCATED -> Component.literal(displayText[0]).withStyle(ChatFormatting.OBFUSCATED);
                };
                save.accept(component);
            }
            parent.run();
        }) {
            @Override
            public Component getName() {
                return Component.translatable(action.titleKey);
            }
        };

        group.addString("text", displayText[0], value -> displayText[0] = value, displayText[0], NON_EMPTY)
                .setNameKey("hpslib.ftbquests.editor.field.display_text");

        switch (action) {
            case WEB_LINK -> group.addString("url", actionValue[0], value -> actionValue[0] = value, actionValue[0], WEB_URL)
                    .setNameKey("hpslib.ftbquests.editor.field.url");
            case HOVER_TEXT -> group.addString("hover", actionValue[0], value -> actionValue[0] = value, actionValue[0], NON_EMPTY)
                    .setNameKey("hpslib.ftbquests.editor.field.hover");
            case COPY -> group.addString("copy", actionValue[0], value -> actionValue[0] = value, actionValue[0], NON_EMPTY)
                    .setNameKey("hpslib.ftbquests.editor.field.copy_value");
            case FONT -> {
                List<Identifier> fonts = new ArrayList<>(getAvailableFonts());
                if (!fonts.contains(font[0])) {
                    fonts.add(font[0]);
                }
                NameMap<Identifier> fontMap = NameMap.of(font[0], fonts)
                        .name(value -> Component.literal(value.toString()))
                        .create();
                group.addEnum("font", font[0], value -> font[0] = value, fontMap, font[0])
                        .setNameKey("hpslib.ftbquests.editor.component.font");
            }
            case TRANSLATION -> group.addString("translation", actionValue[0], value -> actionValue[0] = value, actionValue[0], TECHNICAL_KEY)
                    .setNameKey("hpslib.ftbquests.editor.field.translation_key");
            case COMMAND -> group.addString("command", actionValue[0], value -> actionValue[0] = value, actionValue[0], COMMAND)
                    .setNameKey("hpslib.ftbquests.editor.field.command_value");
            case OBFUSCATED -> {
            }
        }

        new EditConfigScreen(group) {
            @Override
            public Component getTitle() {
                return group.getName();
            }
        }.openGui();
    }

    private static void selectQuestPage(Panel parent, QuestDescriptionEditorAccess editor) {
        EditableQuestObject<Quest> questConfig = new EditableQuestObject<>(QuestObjectType.QUEST);
        new SelectQuestObjectScreen<>(questConfig, accepted -> {
            Quest quest = questConfig.getValue();
            if (accepted && quest != null) {
                String selectedText = editor.hpslib$getSelectedText();
                openQuestPageConfig(
                        parent,
                        quest,
                        selectedText.isBlank() ? quest.getTitle().getString() : selectedText,
                        1,
                        editor::hpslib$insertComponent
                );
            } else {
                parent.run();
            }
        }).openGui();
    }

    private static void openQuestPageConfig(
            Panel parent,
            Quest quest,
            String initialDisplayText,
            int initialPage,
            Consumer<Component> save
    ) {
        int pageCount = Math.max(1, quest.buildDescriptionIndex().size());
        String[] displayText = {initialDisplayText};
        int[] page = {Math.max(1, Math.min(initialPage, pageCount))};

        EditableConfigGroup group = new EditableConfigGroup("hpslib", accepted -> {
            if (accepted) {
                CompoundTag payload = new CompoundTag();
                payload.putString("quest_id", quest.getCodeString());
                payload.putInt("page", page[0]);
                Component component = Component.literal(displayText[0]).withStyle(Style.EMPTY
                        .withColor(ChatFormatting.AQUA)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent.Custom(
                                MultilineTextEditorScreen.QUEST_LINK_ACTION,
                                Optional.of(payload)
                        )));
                save.accept(component);
            }
            parent.run();
        }) {
            @Override
            public Component getName() {
                return Component.translatable("hpslib.ftbquests.editor.component.quest_page");
            }
        };

        group.addString("text", displayText[0], value -> displayText[0] = value, displayText[0], NON_EMPTY)
                .setNameKey("hpslib.ftbquests.editor.field.display_text");
        group.addInt("page", page[0], value -> page[0] = value, page[0], 1, pageCount)
                .setNameKey("hpslib.ftbquests.editor.field.page");
        new EditConfigScreen(group).openGui();
    }

    private static void selectItemHover(Panel parent, QuestDescriptionEditorAccess editor) {
        EditableItemStack itemConfig = new EditableItemStack(1L);
        new SelectItemStackScreen(itemConfig, accepted -> {
            if (accepted && !itemConfig.getValue().isEmpty()) {
                ItemStack stack = itemConfig.getValue();
                String selectedText = editor.hpslib$getSelectedText();
                openItemHoverConfig(
                        parent,
                        stack,
                        selectedText.isBlank() ? stack.getHoverName().getString() : selectedText,
                        editor::hpslib$insertComponent
                );
            } else {
                parent.run();
            }
        }).openGui();
    }

    private static void openItemHoverConfig(
            Panel parent,
            ItemStack selectedStack,
            String initialDisplayText,
            Consumer<Component> save
    ) {
        String[] displayText = {initialDisplayText};
        EditableConfigGroup group = new EditableConfigGroup("hpslib", accepted -> {
            if (accepted) {
                Component component = Component.literal(displayText[0]).withStyle(Style.EMPTY.withHoverEvent(
                        new HoverEvent.ShowItem(ItemStackTemplate.fromNonEmptyStack(selectedStack.copy()))
                ));
                save.accept(component);
            }
            parent.run();
        }) {
            @Override
            public Component getName() {
                return Component.translatable("hpslib.ftbquests.editor.component.item_hover");
            }
        };
        group.addString("text", displayText[0], value -> displayText[0] = value, displayText[0], NON_EMPTY)
                .setNameKey("hpslib.ftbquests.editor.field.display_text");
        new EditConfigScreen(group).openGui();
    }

    private static void openRemoteImageConfig(Panel parent, QuestDescriptionEditorAccess editor) {
        openRemoteImageConfig(
                parent,
                "https://example.com/image.png",
                100,
                100,
                ImageAlign.CENTER,
                true,
                "",
                markup -> editor.hpslib$insertAtEndOfLine("\n" + markup)
        );
    }

    private static void openRemoteImageConfig(
            Panel parent,
            String initialUrl,
            int initialWidth,
            int initialHeight,
            ImageAlign initialAlign,
            boolean initialFit,
            String initialHoverText,
            Consumer<String> save
    ) {
        String[] url = {initialUrl};
        int[] width = {initialWidth};
        int[] height = {initialHeight};
        ImageAlign[] align = {initialAlign};
        boolean[] fit = {initialFit};
        String[] hoverText = {initialHoverText};

        EditableConfigGroup group = new EditableConfigGroup("hpslib", accepted -> {
            if (accepted) {
                save.accept(imageMarkup(url[0], width[0], height[0], align[0], fit[0], hoverText[0]));
            }
            parent.run();
        }) {
            @Override
            public Component getName() {
                return Component.translatable("hpslib.ftbquests.editor.component.remote_image");
            }
        };
        group.addString("url", url[0], value -> url[0] = value, url[0], WEB_URL)
                .setNameKey("hpslib.ftbquests.editor.field.url");
        group.addInt("width", width[0], value -> width[0] = value, width[0], 1, 1000)
                .setNameKey("hpslib.ftbquests.editor.field.width");
        group.addInt("height", height[0], value -> height[0] = value, height[0], 1, 1000)
                .setNameKey("hpslib.ftbquests.editor.field.height");
        group.addEnum("align", align[0], value -> align[0] = value, ImageAlign.NAME_MAP, ImageAlign.CENTER)
                .setNameKey("hpslib.ftbquests.editor.field.align");
        group.addBool("fit", fit[0], value -> fit[0] = value, fit[0])
                .setNameKey("hpslib.ftbquests.editor.field.fit");
        group.addString("hover", hoverText[0], value -> hoverText[0] = value, "", NO_BRACES)
                .setNameKey("hpslib.ftbquests.editor.field.hover_optional");
        new EditConfigScreen(group).openGui();
    }

    // 生成 FTB Library 原生图片标记并按规则转义属性中的空格。
    private static String imageMarkup(
            String icon,
            int width,
            int height,
            ImageAlign align,
            boolean fit,
            String hoverText
    ) {
        StringBuilder markup = new StringBuilder("{image:")
                .append(icon.replace(" ", "%20"))
                .append(" width:").append(width)
                .append(" height:").append(height)
                .append(" align:").append(align.getName());
        if (fit) {
            markup.append(" fit:true");
        }
        if (hoverText != null && !hoverText.isBlank()) {
            markup.append(" text:").append(hoverText.replace(" ", "%20"));
        }
        return markup.append('}').toString();
    }

    private enum TextAction {
        WEB_LINK(
                "hpslib.ftbquests.editor.component.web_link",
                "hpslib.ftbquests.editor.default.web_link",
                "https://example.com"
        ),
        HOVER_TEXT(
                "hpslib.ftbquests.editor.component.hover_text",
                "hpslib.ftbquests.editor.default.hover_text",
                ""
        ),
        COPY(
                "hpslib.ftbquests.editor.component.copy",
                "hpslib.ftbquests.editor.default.copy",
                ""
        ),
        FONT(
                "hpslib.ftbquests.editor.component.font",
                "hpslib.ftbquests.editor.default.font",
                ""
        ),
        TRANSLATION(
                "hpslib.ftbquests.editor.component.translation",
                "hpslib.ftbquests.editor.default.translation",
                "hpslib.example"
        ),
        COMMAND(
                "hpslib.ftbquests.editor.component.command",
                "hpslib.ftbquests.editor.default.command",
                "/help"
        ),
        OBFUSCATED(
                "hpslib.ftbquests.editor.component.obfuscated",
                "hpslib.ftbquests.editor.default.obfuscated",
                ""
        );

        private final String titleKey;
        private final String defaultTextKey;
        private final String defaultValue;

        TextAction(String titleKey, String defaultTextKey, String defaultValue) {
            this.titleKey = titleKey;
            this.defaultTextKey = defaultTextKey;
            this.defaultValue = defaultValue;
        }
    }
}
