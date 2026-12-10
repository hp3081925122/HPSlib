package org.hp.hpslib.ftbquests;

import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

// 仅在检测到 FTB Quests/Library 且目标类字节码特征完全匹配时启用对应 Mixin，
// 直接从 NeoForge IModFile 读取 .class 字节流解析，避免 ModLauncher 阶段 getClassNode 失效。
public final class HpslibFtbQuestsMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger("hpslib.ftbquests.mixin");
    private static final String EDITOR_MIXIN = "org.hp.hpslib.mixin.ftbquests.MultilineTextEditorScreenMixin";
    private static final String TOOLBAR_LEGACY_MIXIN = "org.hp.hpslib.mixin.ftbquests.MultilineTextEditorToolbarMixin";
    private static final String TOOLBAR_LAYOUT_MIXIN = "org.hp.hpslib.mixin.ftbquests.MultilineTextEditorToolbarLayoutMixin";
    private static final String TOOLBAR_INIT_DESC =
            "(Ldev/ftb/mods/ftbquests/client/gui/MultilineTextEditorScreen;Ldev/ftb/mods/ftblibrary/ui/Panel;)V";
    private static final String TEXT_BOX_FIELD_DESC = "Ldev/ftb/mods/ftblibrary/ui/MultilineTextBox;";
    private static final String WIDGET_LAYOUT_RETURN_DESC = "()Ldev/ftb/mods/ftblibrary/ui/WidgetLayout;";

    private boolean ftbQuestsLoaded;

    @Override
    public void onLoad(String mixinPackage) {
        LoadingModList modList = LoadingModList.get();
        this.ftbQuestsLoaded = modList != null
                && modList.getModFileById("ftbquests") != null
                && modList.getModFileById("ftblibrary") != null;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!this.ftbQuestsLoaded) {
            return false;
        }
        ClassNode targetNode = readFtbClassNode(targetClassName);
        if (targetNode == null) {
            LOGGER.warn("Skip HPSlib FTB mixin {} because target class {} is missing", mixinClassName, targetClassName);
            return false;
        }

        if (EDITOR_MIXIN.equals(mixinClassName)) {
            boolean compatible = hasField(targetNode, "textBox", TEXT_BOX_FIELD_DESC)
                    && hasMethod(targetNode, "insertAtEndOfLine", "(Ljava/lang/String;)V");
            if (!compatible) {
                LOGGER.warn("Skip {} because {} signature changed in installed FTB Quests", mixinClassName, targetClassName);
            }
            return compatible;
        }

        if (TOOLBAR_LEGACY_MIXIN.equals(mixinClassName)) {
            MethodNode alignMethod = findMethod(targetNode, "alignWidgets", "()V");
            boolean matched = hasMethod(targetNode, "<init>", TOOLBAR_INIT_DESC)
                    && hasMethod(targetNode, "addWidgets", "()V")
                    && alignMethod != null
                    && hasIntConstant(alignMethod, 223);
            if (matched) {
                LOGGER.info("Enabled legacy FTB toolbar mixin {} for {}", mixinClassName, targetClassName);
            }
            return matched;
        }

        if (TOOLBAR_LAYOUT_MIXIN.equals(mixinClassName)) {
            boolean hasLegacyAlign = findMethod(targetNode, "alignWidgets", "()V") != null;
            boolean compatible = !hasLegacyAlign
                    && hasMethod(targetNode, "<init>", TOOLBAR_INIT_DESC)
                    && hasMethod(targetNode, "addWidgets", "()V")
                    && hasMethod(targetNode, "getLayout", WIDGET_LAYOUT_RETURN_DESC);
            if (compatible) {
                LOGGER.info("Enabled layout FTB toolbar mixin {} for {}", mixinClassName, targetClassName);
            } else if (!hasLegacyAlign) {
                LOGGER.warn("Skip {} because {} layout signature changed in installed FTB Quests", mixinClassName, targetClassName);
            }
            return compatible;
        }

        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    private static ClassNode readFtbClassNode(String className) {
        String relPath = className.replace('.', '/') + ".class";
        LoadingModList modList = LoadingModList.get();
        if (modList != null) {
            ModFileInfo ftbQuests = modList.getModFileById("ftbquests");
            if (ftbQuests != null) {
                Path resource = ftbQuests.getFile().findResource(relPath.split("/"));
                if (resource != null && Files.exists(resource)) {
                    try (InputStream in = Files.newInputStream(resource)) {
                        ClassNode node = new ClassNode();
                        new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                        return node;
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        try (InputStream in = MixinService.getService().getResourceAsStream(relPath)) {
            if (in != null) {
                ClassNode node = new ClassNode();
                new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                return node;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean hasField(ClassNode node, String name, String desc) {
        for (FieldNode field : node.fields) {
            if (name.equals(field.name) && desc.equals(field.desc)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasMethod(ClassNode node, String name, String desc) {
        return findMethod(node, name, desc) != null;
    }

    private static MethodNode findMethod(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (name.equals(method.name) && desc.equals(method.desc)) {
                return method;
            }
        }
        return null;
    }

    private static boolean hasIntConstant(MethodNode method, int targetValue) {
        if (method.instructions == null) {
            return false;
        }
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof IntInsnNode intInsn && intInsn.operand == targetValue) {
                return true;
            }
            if (insn instanceof LdcInsnNode ldcInsn
                    && ldcInsn.cst instanceof Integer intValue
                    && intValue == targetValue) {
                return true;
            }
        }
        return false;
    }
}
