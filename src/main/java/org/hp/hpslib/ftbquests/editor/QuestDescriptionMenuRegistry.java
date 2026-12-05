package org.hp.hpslib.ftbquests.editor;

import dev.ftb.mods.ftblibrary.client.gui.widget.ContextMenuItem;
import dev.ftb.mods.ftblibrary.client.gui.widget.Panel;
import dev.ftb.mods.ftblibrary.icon.Icon;
import dev.ftb.mods.ftblibrary.icon.Icons;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

// FTB Quests 任务描述编辑器工具栏统一「+ 插入组件」分级菜单注册表：
// 供所有 FTB Quests 附属向同一工具栏按钮下挂载菜单项或自定义分组，避免多模组重复抢占工具栏按钮位置。
public final class QuestDescriptionMenuRegistry {
    // 预置的三个标准一级分类，与任务描述编辑器的常规组件心智保持一致。
    public enum StandardGroup {
        NAVIGATION("hpslib:navigation", "hpslib.ftbquests.editor.group.navigation", 100),
        MEDIA("hpslib:media", "hpslib.ftbquests.editor.group.media", 200),
        TEXT("hpslib:text", "hpslib.ftbquests.editor.group.text", 300);

        private final String id;
        private final String translationKey;
        private final int defaultOrder;

        StandardGroup(String id, String translationKey, int defaultOrder) {
            this.id = id;
            this.translationKey = translationKey;
            this.defaultOrder = defaultOrder;
        }

        public String id() {
            return id;
        }

        public String translationKey() {
            return translationKey;
        }

        public int defaultOrder() {
            return defaultOrder;
        }
    }

    // 动态菜单项提供器，每次打开「+ 插入组件」菜单时按需收集条目（可结合运行期状态动态增删）。
    @FunctionalInterface
    public interface MenuItemProvider {
        void collect(Panel parent, QuestDescriptionEditorAccess editor, List<ContextMenuItem> items);
    }

    private static final class GroupEntry {
        private final String id;
        private final Supplier<Component> title;
        private final Supplier<Icon> icon;
        private final int order;
        private final int sequence;
        private final Map<String, ProviderEntry> providers = new LinkedHashMap<>();

        private GroupEntry(String id, Supplier<Component> title, Supplier<Icon> icon, int order, int sequence) {
            this.id = id;
            this.title = title;
            this.icon = icon;
            this.order = order;
            this.sequence = sequence;
        }
    }

    private static final class ProviderEntry {
        private final String id;
        private final int order;
        private final int sequence;
        private final MenuItemProvider provider;

        private ProviderEntry(String id, int order, int sequence, MenuItemProvider provider) {
            this.id = id;
            this.order = order;
            this.sequence = sequence;
            this.provider = provider;
        }
    }

    private static final Object LOCK = new Object();
    private static final AtomicInteger SEQUENCE = new AtomicInteger(0);
    private static final Map<String, GroupEntry> GROUPS = new LinkedHashMap<>();
    private static final Map<String, ProviderEntry> ROOT_PROVIDERS = new LinkedHashMap<>();

    static {
        // 延迟获取 Icons 常量，避免在客户端初始化前过早触发 FTB Library 贴图类加载。
        registerGroup(
                StandardGroup.NAVIGATION.id(),
                () -> Component.translatable(StandardGroup.NAVIGATION.translationKey()),
                () -> Icons.GLOBE,
                StandardGroup.NAVIGATION.defaultOrder()
        );
        registerGroup(
                StandardGroup.MEDIA.id(),
                () -> Component.translatable(StandardGroup.MEDIA.translationKey()),
                () -> Icons.ART,
                StandardGroup.MEDIA.defaultOrder()
        );
        registerGroup(
                StandardGroup.TEXT.id(),
                () -> Component.translatable(StandardGroup.TEXT.translationKey()),
                () -> Icons.NOTES,
                StandardGroup.TEXT.defaultOrder()
        );
    }

    private QuestDescriptionMenuRegistry() {
    }

    // 注册自定义一级分组（若相同 groupId 已存在，则更新其标题、图标与排序并保留已挂载的提供器）。
    public static void registerGroup(String groupId, Supplier<Component> title, Supplier<Icon> icon, int order) {
        Objects.requireNonNull(groupId, "groupId");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(icon, "icon");
        synchronized (LOCK) {
            GroupEntry existing = GROUPS.get(groupId);
            GroupEntry replacement = new GroupEntry(
                    groupId,
                    title,
                    icon,
                    order,
                    existing != null ? existing.sequence : SEQUENCE.incrementAndGet()
            );
            if (existing != null) {
                replacement.providers.putAll(existing.providers);
            }
            GROUPS.put(groupId, replacement);
        }
    }

    // 向预置标准分组注册批量/动态菜单项提供器（默认排序 0）。
    public static void registerGroupProvider(StandardGroup group, String providerId, MenuItemProvider provider) {
        registerGroupProvider(group, providerId, 0, provider);
    }

    // 向预置标准分组注册批量/动态菜单项提供器（order 越小越靠前）。
    public static void registerGroupProvider(StandardGroup group, String providerId, int order, MenuItemProvider provider) {
        Objects.requireNonNull(group, "group");
        registerGroupProvider(group.id(), providerId, order, provider);
    }

    // 向指定 groupId 的一级分组注册菜单项提供器（同 providerId 重复注册时幂等覆盖）。
    public static void registerGroupProvider(String groupId, String providerId, int order, MenuItemProvider provider) {
        Objects.requireNonNull(groupId, "groupId");
        Objects.requireNonNull(providerId, "providerId");
        Objects.requireNonNull(provider, "provider");
        synchronized (LOCK) {
            GroupEntry group = GROUPS.get(groupId);
            if (group == null) {
                throw new IllegalArgumentException("Unknown quest description menu group: " + groupId);
            }
            group.providers.put(providerId, new ProviderEntry(providerId, order, SEQUENCE.incrementAndGet(), provider));
        }
    }

    // 便捷重载：直接向标准分组注册单个静态菜单项。
    public static void registerItem(
            StandardGroup group,
            String itemId,
            int order,
            Supplier<Component> title,
            Supplier<Icon> icon,
            BiConsumer<Panel, QuestDescriptionEditorAccess> action
    ) {
        Objects.requireNonNull(group, "group");
        registerItem(group.id(), itemId, order, title, icon, action);
    }

    // 便捷重载：直接向指定分组注册单个静态菜单项。
    public static void registerItem(
            String groupId,
            String itemId,
            int order,
            Supplier<Component> title,
            Supplier<Icon> icon,
            BiConsumer<Panel, QuestDescriptionEditorAccess> action
    ) {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(icon, "icon");
        Objects.requireNonNull(action, "action");
        registerGroupProvider(groupId, itemId, order, (parent, editor, items) -> items.add(
                new ContextMenuItem(title.get(), icon.get(), button -> action.accept(parent, editor))
        ));
    }

    // 在「+ 插入组件」根菜单末尾注册自定义一级条目或独立子菜单。
    public static void registerRootProvider(String providerId, int order, MenuItemProvider provider) {
        Objects.requireNonNull(providerId, "providerId");
        Objects.requireNonNull(provider, "provider");
        synchronized (LOCK) {
            ROOT_PROVIDERS.put(providerId, new ProviderEntry(providerId, order, SEQUENCE.incrementAndGet(), provider));
        }
    }

    // 判断是否至少有一个附属向统一菜单注册了条目；无任何条目时工具栏保持 FTB 原生布局不显示「+」按钮。
    public static boolean hasEntries() {
        synchronized (LOCK) {
            if (!ROOT_PROVIDERS.isEmpty()) {
                return true;
            }
            for (GroupEntry group : GROUPS.values()) {
                if (!group.providers.isEmpty()) {
                    return true;
                }
            }
            return false;
        }
    }

    // 按分组排序与提供器排序收集全部有效条目，并打开 FTB 原生多级上下文菜单。
    public static void open(Panel parent, QuestDescriptionEditorAccess editor) {
        List<GroupEntry> sortedGroups;
        List<ProviderEntry> sortedRoots;
        synchronized (LOCK) {
            sortedGroups = new ArrayList<>(GROUPS.values());
            sortedRoots = new ArrayList<>(ROOT_PROVIDERS.values());
        }
        sortedGroups.sort(Comparator.comparingInt((GroupEntry g) -> g.order).thenComparingInt(g -> g.sequence));
        sortedRoots.sort(Comparator.comparingInt((ProviderEntry p) -> p.order).thenComparingInt(p -> p.sequence));

        List<ContextMenuItem> rootItems = new ArrayList<>();
        for (GroupEntry group : sortedGroups) {
            List<ProviderEntry> providers;
            synchronized (LOCK) {
                providers = new ArrayList<>(group.providers.values());
            }
            List<ContextMenuItem> groupItems = new ArrayList<>();
            // 自动在标准分组顶部注入原版 FTB Quests / Minecraft 自带组件（零第三方依赖），使仅安装单个轻量附属时菜单依然完整。
            collectBuiltinItems(group.id, parent, editor, groupItems);
            if (!providers.isEmpty()) {
                providers.sort(Comparator.comparingInt((ProviderEntry p) -> p.order).thenComparingInt(p -> p.sequence));
                for (ProviderEntry entry : providers) {
                    entry.provider.collect(parent, editor, groupItems);
                }
            }
            if (!groupItems.isEmpty()) {
                rootItems.add(ContextMenuItem.subMenu(group.title.get(), group.icon.get(), groupItems));
            }
        }

        for (ProviderEntry rootProvider : sortedRoots) {
            rootProvider.provider.collect(parent, editor, rootItems);
        }

        if (!rootItems.isEmpty()) {
            parent.getGui().openContextMenu(rootItems);
        }
    }

    private static void collectBuiltinItems(
            String groupId,
            Panel parent,
            QuestDescriptionEditorAccess editor,
            List<ContextMenuItem> out
    ) {
        if (StandardGroup.NAVIGATION.id().equals(groupId)) {
            VanillaQuestDescriptionComponents.collectNavigationItems(parent, editor, out);
        } else if (StandardGroup.MEDIA.id().equals(groupId)) {
            VanillaQuestDescriptionComponents.collectMediaItems(parent, editor, out);
        } else if (StandardGroup.TEXT.id().equals(groupId)) {
            VanillaQuestDescriptionComponents.collectTextItems(parent, editor, out);
        }
    }
}
