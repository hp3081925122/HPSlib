package org.hp.hpslib.command;

import com.mojang.brigadier.CommandDispatcher;
import java.util.Collection;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.hp.hpslib.Hpslib;

/** 开发与测试辅助指令：提供 /hptest protect 一键施加无粒子保护效果。 */
@Mod.EventBusSubscriber(modid = Hpslib.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HpTestCommands {
    // 抗性 V 对应等级索引 4（0=I .. 4=V）。
    private static final int RESISTANCE_V_AMPLIFIER = 4;
    // 瞬间治疗按 4 << amplifier 计算回血量，10 级可瞬间回满 4096 点生命且不残留状态图标。
    private static final int INSTANT_HEALTH_AMPLIFIER = 10;

    private HpTestCommands() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("hptest")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("protect")
                        .executes(ctx -> applyProtect(ctx.getSource(), List.of(ctx.getSource().getEntityOrException())))
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .executes(ctx -> applyProtect(ctx.getSource(), EntityArgument.getEntities(ctx, "targets"))))));
    }

    private static int applyProtect(CommandSourceStack source, Collection<? extends Entity> targets) {
        int applied = 0;
        LivingEntity lastLiving = null;
        for (Entity entity : targets) {
            if (entity instanceof LivingEntity living && living.isAlive()) {
                // visible=false 关闭药水粒子，避免测试时遮挡视野。
                living.addEffect(new MobEffectInstance(
                        MobEffects.DAMAGE_RESISTANCE, MobEffectInstance.INFINITE_DURATION, RESISTANCE_V_AMPLIFIER, false, false, true));
                living.addEffect(new MobEffectInstance(
                        MobEffects.HEAL, 1, INSTANT_HEALTH_AMPLIFIER, false, false, false));
                living.addEffect(new MobEffectInstance(
                        MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false, true));
                lastLiving = living;
                applied++;
            }
        }
        if (applied == 1 && lastLiving != null) {
            Component targetName = lastLiving.getDisplayName();
            source.sendSuccess(() -> Component.translatable("command.hpslib.hptest.protect.single", targetName), true);
        } else if (applied > 1) {
            int count = applied;
            source.sendSuccess(() -> Component.translatable("command.hpslib.hptest.protect.multiple", count), true);
        }
        return applied;
    }
}
