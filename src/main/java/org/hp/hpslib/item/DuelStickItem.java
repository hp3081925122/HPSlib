package org.hp.hpslib.item;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.monster.warden.WardenAi;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.hp.hpslib.Hpslib;

/** 斗兽棒：右键先后选中两个生物，强制令双方互相索敌；潜行右键空气清除已选目标。 */
@Mod.EventBusSubscriber(modid = Hpslib.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DuelStickItem extends Item {
    private static final long ANGER_MEMORY_TICKS = 600L;
    private static final Map<UUID, Selection> SELECTIONS = new ConcurrentHashMap<>();

    private record Selection(UUID entityId, ResourceKey<Level> dimension) {
    }

    public DuelStickItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide && SELECTIONS.remove(player.getUUID()) != null) {
                player.displayClientMessage(Component.translatable("message.hpslib.duel_stick.cleared"), true);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        return InteractionResultHolder.pass(stack);
    }

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getItemStack().getItem() instanceof DuelStickItem)) {
            return;
        }
        Mob target = resolveMob(event.getTarget());
        if (target == null) {
            return;
        }
        // 拦截生物原生右键交互（如村民交易、骑乘马匹、令狼坐下），统一交由斗兽棒处理。
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        event.setCanceled(true);
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            handleSelect(serverLevel, event.getEntity(), target);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        SELECTIONS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        SELECTIONS.clear();
    }

    private static Mob resolveMob(Entity entity) {
        Entity current = entity;
        while (current instanceof PartEntity<?> part) {
            current = part.getParent();
        }
        return current instanceof Mob mob ? mob : null;
    }

    private static void handleSelect(ServerLevel level, Player player, Mob target) {
        if (!target.isAlive()) {
            return;
        }
        UUID playerId = player.getUUID();
        Selection previous = SELECTIONS.get(playerId);
        if (previous == null) {
            SELECTIONS.put(playerId, new Selection(target.getUUID(), level.dimension()));
            player.displayClientMessage(
                    Component.translatable("message.hpslib.duel_stick.selected", target.getDisplayName()), true);
            return;
        }
        if (previous.entityId().equals(target.getUUID())) {
            player.displayClientMessage(Component.translatable("message.hpslib.duel_stick.same_mob"), true);
            return;
        }
        Mob first = null;
        if (previous.dimension().equals(level.dimension())) {
            Entity entity = level.getEntity(previous.entityId());
            if (entity instanceof Mob mob && mob.isAlive()) {
                first = mob;
            }
        }
        if (first == null) {
            SELECTIONS.put(playerId, new Selection(target.getUUID(), level.dimension()));
            player.displayClientMessage(
                    Component.translatable("message.hpslib.duel_stick.expired", target.getDisplayName()), true);
            return;
        }
        SELECTIONS.remove(playerId);
        forceMutualTarget(first, target);
        player.displayClientMessage(
                Component.translatable("message.hpslib.duel_stick.started", first.getDisplayName(), target.getDisplayName()),
                true);
    }

    /** 令两个生物互相锁定为攻击目标，同时兼容普通 Goal AI、中立生物仇恨、Brain AI 与监守者怒气。 */
    public static void forceMutualTarget(Mob first, Mob second) {
        if (first == null || second == null || first == second || !first.isAlive() || !second.isAlive()) {
            return;
        }
        aggravate(first, second);
        aggravate(second, first);
    }

    private static void aggravate(Mob attacker, Mob victim) {
        attacker.setTarget(victim);
        attacker.setLastHurtByMob(victim);
        attacker.setAggressive(true);

        if (attacker instanceof NeutralMob neutral) {
            neutral.setPersistentAngerTarget(victim.getUUID());
            neutral.startPersistentAngerTimer();
        }
        if (attacker instanceof Warden warden) {
            // 防止通过带 NBT 的 /summon 或待机超时的监守者因缺少 DIG_COOLDOWN 而优先钻地消失。
            warden.getBrain().setMemoryWithExpiry(MemoryModuleType.DIG_COOLDOWN, Unit.INSTANCE, WardenAi.DIGGING_COOLDOWN);
            if (warden.getPose() == Pose.DIGGING) {
                warden.setPose(Pose.STANDING);
            }
            warden.increaseAngerAt(victim, 150, true);
            warden.setAttackTarget(victim);
            WardenAi.updateActivity(warden);
        }

        Brain<?> brain = attacker.getBrain();
        if (brain.checkMemory(MemoryModuleType.PACIFIED, MemoryStatus.REGISTERED)) {
            brain.eraseMemory(MemoryModuleType.PACIFIED);
        }
        if (brain.checkMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE, MemoryStatus.REGISTERED)) {
            brain.eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
        }
        if (brain.checkMemory(MemoryModuleType.ATTACK_TARGET, MemoryStatus.REGISTERED)) {
            brain.setMemory(MemoryModuleType.ATTACK_TARGET, victim);
        }
        if (brain.checkMemory(MemoryModuleType.ANGRY_AT, MemoryStatus.REGISTERED)) {
            brain.setMemoryWithExpiry(MemoryModuleType.ANGRY_AT, victim.getUUID(), ANGER_MEMORY_TICKS);
        }
    }
}
