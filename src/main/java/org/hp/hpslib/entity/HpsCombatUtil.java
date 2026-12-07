package org.hp.hpslib.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

// 跨版本生物与首领战斗通用工具（26.1.2 / 26.2 NeoForge）：
// 统一封装受击退抗性缩放的推拉击退、基于基础攻击力的倍率伤害、百分比血量判定、伤害上限保护、空间范围索敌与精确地面高度探测。
public final class HpsCombatUtil {
    public static final double DEFAULT_MAX_LAUNCH_VELOCITY = 0.85D;

    private HpsCombatUtil() {
    }

    // ==================== 生命比例与伤害计算 ====================

    // 计算实体当前生命值占最大生命值的比例（范围 0.0 ~ 1.0，适用于按百分比转阶段与触发技能）。
    public static float healthRatio(@Nullable LivingEntity entity) {
        if (entity == null) {
            return 0.0F;
        }
        float max = entity.getMaxHealth();
        if (!Float.isFinite(max) || max <= 0.0F) {
            return 0.0F;
        }
        return Mth.clamp(entity.getHealth() / max, 0.0F, 1.0F);
    }

    // 判断实体当前血量百分比是否不高于指定阈值（如 0.5F 表示半血，0.25F 表示四分之一血）。
    public static boolean isBelowHealthPercent(@Nullable LivingEntity entity, float ratioThreshold) {
        return entity != null && entity.isAlive() && healthRatio(entity) <= ratioThreshold;
    }

    // 读取实体当前有效基础攻击力；缺少 ATTACK_DAMAGE 属性或数值非法时回退到 fallback。
    public static double attackDamage(@Nullable Entity attacker, double fallback) {
        if (attacker instanceof LivingEntity living && living.getAttribute(Attributes.ATTACK_DAMAGE) != null) {
            double value = living.getAttributeValue(Attributes.ATTACK_DAMAGE);
            if (Double.isFinite(value) && value > 0.0D) {
                return value;
            }
        }
        return Double.isFinite(fallback) && fallback > 0.0D ? fallback : 0.0D;
    }

    // 按实体基础攻击力乘以技能倍率计算最终伤害（自动过滤 NaN/负值与溢出）。
    public static float scaledSkillDamage(@Nullable Entity attacker, double multiplier, double fallbackAttack) {
        if (!Double.isFinite(multiplier) || multiplier <= 0.0D) {
            return 0.0F;
        }
        double base = attackDamage(attacker, fallbackAttack);
        if (base <= 0.0D) {
            return 0.0F;
        }
        double total = base * multiplier;
        if (!Double.isFinite(total) || total <= 0.0D) {
            return 0.0F;
        }
        return (float) Math.min(Float.MAX_VALUE, total);
    }

    // 跨版本统一对目标施加伤害（26.x 自动在服务端调用 LivingEntity#hurtServer）。
    public static boolean hurtEntity(@Nullable LivingEntity target, @Nullable DamageSource source, float amount) {
        if (target == null || source == null || !Float.isFinite(amount) || amount <= 0.0F) {
            return false;
        }
        if (target.level() instanceof ServerLevel serverLevel) {
            return target.hurtServer(serverLevel, source, amount);
        }
        return false;
    }

    // 使用攻击者基础攻击力乘以技能倍率，以 mobAttack 伤害源攻击目标。
    public static boolean hurtWithMultiplier(
            @Nullable LivingEntity attacker,
            @Nullable LivingEntity target,
            double multiplier,
            double fallbackAttack
    ) {
        if (attacker == null || target == null) {
            return false;
        }
        float damage = scaledSkillDamage(attacker, multiplier, fallbackAttack);
        if (damage <= 0.0F) {
            return false;
        }
        return hurtEntity(target, attacker.damageSources().mobAttack(attacker), damage);
    }

    // 施加指定伤害但保留目标原有速度矢量（用于持续光束、灼烧或多段技能避免打乱自定义击退）。
    public static boolean hurtNoKnockback(@Nullable LivingEntity target, @Nullable DamageSource source, float amount) {
        if (target == null || source == null || !Float.isFinite(amount) || amount <= 0.0F) {
            return false;
        }
        Vec3 motion = target.getDeltaMovement();
        boolean marked = target.hurtMarked;
        boolean hit = hurtEntity(target, source, amount);
        if (hit) {
            target.setDeltaMovement(motion);
            target.hurtMarked = marked;
        }
        return hit;
    }

    // 判断是否为应当无视单次伤害上限与护盾的即死类伤害源（/kill 指令与掉入虚空）。
    public static boolean isKillBypassSource(@Nullable DamageSource source) {
        return source != null && (source.is(DamageTypes.GENERIC_KILL) || source.is(DamageTypes.FELL_OUT_OF_WORLD));
    }

    // 对常规伤害施加单次伤害上限封顶（自动放行 /kill 与虚空伤害）。
    public static float capDamage(@Nullable DamageSource source, float amount, double maxDamage) {
        if (maxDamage <= 0.0D || !Double.isFinite(maxDamage) || isKillBypassSource(source)) {
            return amount;
        }
        return Math.min(amount, (float) maxDamage);
    }

    // ==================== 受击退抗性影响的推拉控制 ====================

    // 计算目标受击退抗性折减后的有效受力系数（抗性 0.0 返回 1.0，抗性 >= 1.0 返回 0.0）。
    public static double knockbackResistFactor(@Nullable LivingEntity target) {
        if (target == null || target.getAttribute(Attributes.KNOCKBACK_RESISTANCE) == null) {
            return 1.0D;
        }
        double resist = target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE);
        if (!Double.isFinite(resist)) {
            return 1.0D;
        }
        return Mth.clamp(1.0D - resist, 0.0D, 1.0D);
    }

    // 沿指定水平方向施加受击退抗性折减的安全击退，并限制最大纵向击飞速度防止把玩家顶出战场。
    public static void applyKnockback(
            @Nullable LivingEntity target,
            double dirX,
            double dirZ,
            double horizontal,
            double vertical
    ) {
        applyKnockback(target, dirX, dirZ, horizontal, vertical, DEFAULT_MAX_LAUNCH_VELOCITY);
    }

    // 沿指定水平方向施加受击退抗性折减的安全击退，可自定义最大纵向速度上限。
    public static void applyKnockback(
            @Nullable LivingEntity target,
            double dirX,
            double dirZ,
            double horizontal,
            double vertical,
            double maxUpVelocity
    ) {
        if (target == null || !target.isAlive()) {
            return;
        }
        double factor = knockbackResistFactor(target);
        if (factor <= 1.0E-4D) {
            return;
        }
        double lenSq = dirX * dirX + dirZ * dirZ;
        double nx;
        double nz;
        if (lenSq < 1.0E-6D) {
            float angle = target.getRandom().nextFloat() * Mth.TWO_PI;
            nx = Mth.cos(angle);
            nz = Mth.sin(angle);
        } else {
            double inv = 1.0D / Math.sqrt(lenSq);
            nx = dirX * inv;
            nz = dirZ * inv;
        }
        double pushH = Math.max(0.0D, horizontal) * factor;
        double pushV = Math.max(0.0D, vertical) * factor;
        Vec3 current = target.getDeltaMovement();
        double nextY = current.y + pushV;
        if (Double.isFinite(maxUpVelocity) && maxUpVelocity > 0.0D && nextY > maxUpVelocity) {
            nextY = Math.max(current.y, maxUpVelocity);
        }
        target.setDeltaMovement(current.x + nx * pushH, nextY, current.z + nz * pushH);
        target.needsSync = true;
        if (target instanceof ServerPlayer) {
            target.hurtMarked = true;
        }
    }

    // 以指定中心点为原点向外推开目标（自动按击退抗性折减并封顶竖直击飞速度）。
    public static void knockbackFrom(
            @Nullable LivingEntity target,
            @Nullable Vec3 origin,
            double horizontal,
            double vertical,
            double maxUpVelocity
    ) {
        if (target == null || origin == null) {
            return;
        }
        applyKnockback(target, target.getX() - origin.x, target.getZ() - origin.z, horizontal, vertical, maxUpVelocity);
    }

    // 将目标朝指定点拉扯（同样受击退抗性折减，避免黑洞/漩涡技能无视防击退词条）。
    public static void pullToward(@Nullable LivingEntity target, @Nullable Vec3 point, double strength, boolean horizontalOnly) {
        if (target == null || point == null || !target.isAlive() || strength <= 0.0D) {
            return;
        }
        double factor = knockbackResistFactor(target);
        if (factor <= 1.0E-4D) {
            return;
        }
        Vec3 diff = point.subtract(target.position());
        if (horizontalOnly) {
            diff = new Vec3(diff.x, 0.0D, diff.z);
        }
        if (diff.lengthSqr() < 0.04D) {
            return;
        }
        Vec3 add = diff.normalize().scale(strength * factor);
        target.setDeltaMovement(target.getDeltaMovement().add(add));
        target.needsSync = true;
        if (target instanceof ServerPlayer) {
            target.hurtMarked = true;
        }
    }

    // ==================== 空间范围目标筛选 ====================

    // 标准敌对目标过滤：存活、非自身、非同盟、排除创造与旁观玩家。
    public static boolean isValidHostileTarget(@Nullable Entity attacker, @Nullable LivingEntity candidate) {
        if (candidate == null || !candidate.isAlive() || candidate.isRemoved() || candidate == attacker) {
            return false;
        }
        if (attacker != null && attacker.isAlliedTo(candidate)) {
            return false;
        }
        if (candidate instanceof Player player) {
            return !player.isCreative() && !player.isSpectator();
        }
        return true;
    }

    // 查找球形范围内的有效目标（以实体包围盒中点测距）。
    public static List<LivingEntity> findTargetsInRadius(
            @Nullable Level level,
            @Nullable Entity attacker,
            @Nullable Vec3 center,
            double radius,
            @Nullable Predicate<LivingEntity> extraFilter
    ) {
        if (level == null || center == null || radius <= 0.0D) {
            return Collections.emptyList();
        }
        double rSq = radius * radius;
        AABB box = new AABB(center, center).inflate(radius + 1.0D);
        return level.getEntitiesOfClass(LivingEntity.class, box, e -> {
            if (!isValidHostileTarget(attacker, e)) {
                return false;
            }
            if (extraFilter != null && !extraFilter.test(e)) {
                return false;
            }
            Vec3 mid = e.position().add(0.0D, e.getBbHeight() * 0.5D, 0.0D);
            double reach = radius + e.getBbWidth() * 0.5D;
            return mid.distanceToSqr(center) <= Math.max(rSq, reach * reach);
        });
    }

    // 查找竖直圆柱范围内的有效目标（常用于地面光圈、震荡波与落点范围判定）。
    public static List<LivingEntity> findTargetsInCylinder(
            @Nullable Level level,
            @Nullable Entity attacker,
            @Nullable Vec3 center,
            double radius,
            double downExtent,
            double upExtent,
            @Nullable Predicate<LivingEntity> extraFilter
    ) {
        if (level == null || center == null || radius <= 0.0D) {
            return Collections.emptyList();
        }
        AABB box = new AABB(
                center.x - radius - 1.0D, center.y - Math.max(0.0D, downExtent), center.z - radius - 1.0D,
                center.x + radius + 1.0D, center.y + Math.max(0.0D, upExtent), center.z + radius + 1.0D
        );
        return level.getEntitiesOfClass(LivingEntity.class, box, e -> {
            if (!isValidHostileTarget(attacker, e)) {
                return false;
            }
            if (extraFilter != null && !extraFilter.test(e)) {
                return false;
            }
            double dx = e.getX() - center.x;
            double dz = e.getZ() - center.z;
            double reach = radius + e.getBbWidth() * 0.5D;
            return dx * dx + dz * dz <= reach * reach;
        });
    }

    // 查找胶囊线段范围内的有效目标（常用于光束、冲锋路径、激光与线性地裂）。
    public static List<LivingEntity> findTargetsOnSegment(
            @Nullable Level level,
            @Nullable Entity attacker,
            @Nullable Vec3 from,
            @Nullable Vec3 to,
            double radius,
            @Nullable Predicate<LivingEntity> extraFilter
    ) {
        if (level == null || from == null || to == null || radius < 0.0D) {
            return Collections.emptyList();
        }
        AABB box = new AABB(from, to).inflate(radius + 1.5D);
        Vec3 dir = to.subtract(from);
        double lenSq = dir.lengthSqr();
        List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, box,
                e -> isValidHostileTarget(attacker, e) && (extraFilter == null || extraFilter.test(e)));
        if (candidates.isEmpty()) {
            return Collections.emptyList();
        }
        List<LivingEntity> result = new ArrayList<>(candidates.size());
        for (LivingEntity entity : candidates) {
            Vec3 mid = entity.position().add(0.0D, entity.getBbHeight() * 0.5D, 0.0D);
            double t = lenSq > 1.0E-6D ? Mth.clamp(mid.subtract(from).dot(dir) / lenSq, 0.0D, 1.0D) : 0.0D;
            Vec3 closest = from.add(dir.scale(t));
            double reach = radius + entity.getBbWidth() * 0.5D;
            double halfH = entity.getBbHeight() * 0.5D;
            if (closest.distanceToSqr(mid) <= reach * reach + halfH * halfH) {
                result.add(entity);
            }
        }
        return result;
    }

    // 查找水平扇形区域内的有效目标（halfAngleRadians 为半张角弧度，常用于顺劈、吐息与扇形预警）。
    public static List<LivingEntity> findTargetsInCone(
            @Nullable Level level,
            @Nullable Entity attacker,
            @Nullable Vec3 origin,
            @Nullable Vec3 forward,
            double range,
            double halfAngleRadians,
            double verticalTolerance,
            @Nullable Predicate<LivingEntity> extraFilter
    ) {
        if (level == null || origin == null || forward == null || range <= 0.0D) {
            return Collections.emptyList();
        }
        Vec3 flatForward = new Vec3(forward.x, 0.0D, forward.z);
        if (flatForward.lengthSqr() < 1.0E-6D) {
            return Collections.emptyList();
        }
        flatForward = flatForward.normalize();
        double minCos = Math.cos(Mth.clamp(halfAngleRadians, 0.0D, Math.PI));
        List<LivingEntity> cylinder = findTargetsInCylinder(level, attacker, origin, range, verticalTolerance, verticalTolerance, extraFilter);
        if (cylinder.isEmpty()) {
            return Collections.emptyList();
        }
        List<LivingEntity> result = new ArrayList<>(cylinder.size());
        for (LivingEntity entity : cylinder) {
            Vec3 toTarget = new Vec3(entity.getX() - origin.x, 0.0D, entity.getZ() - origin.z);
            if (toTarget.lengthSqr() < 1.0E-4D) {
                result.add(entity);
                continue;
            }
            if (toTarget.normalize().dot(flatForward) >= minCos) {
                result.add(entity);
            }
        }
        return result;
    }

    // ==================== 地形采样、射线与几何距离 ====================

    // 探测指定坐标附近最近的实心碰撞箱顶面 Y 坐标（先上浮脱离埋地再向下搜索，失败返回原 y）。
    public static double findGroundY(@Nullable Level level, double x, double y, double z, int maxUp, int maxDown) {
        if (level == null) {
            return y;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(Mth.floor(x), Mth.floor(y + 0.5D), Mth.floor(z));
        if (solidTopY(level, pos) != null) {
            for (int i = 0; i < Math.max(0, maxUp); i++) {
                pos.move(Direction.UP);
                if (solidTopY(level, pos) == null) {
                    pos.move(Direction.DOWN);
                    Double top = solidTopY(level, pos);
                    return top != null ? top : y;
                }
            }
            return y;
        }
        for (int i = 0; i < Math.max(0, maxDown); i++) {
            pos.move(Direction.DOWN);
            Double top = solidTopY(level, pos);
            if (top != null) {
                return top;
            }
        }
        return y;
    }

    // 将三维坐标垂直吸附到最近的实心碰撞箱顶面。
    public static Vec3 snapToGround(@Nullable Level level, Vec3 pos, int maxUp, int maxDown) {
        return new Vec3(pos.x, findGroundY(level, pos.x, pos.y, pos.z, maxUp, maxDown), pos.z);
    }

    // 沿射线检测碰撞箱方块阻挡，命中时返回交点坐标，未命中返回终点 to。
    public static Vec3 clipBlocks(@Nullable Level level, Vec3 from, Vec3 to, @Nullable Entity viewer) {
        if (level == null || viewer == null) {
            return to;
        }
        HitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer));
        return hit.getType() == HitResult.Type.MISS ? to : hit.getLocation();
    }

    // 判断两点之间是否存在碰撞箱方块视线遮挡。
    public static boolean isLineOfSightBlocked(@Nullable Level level, Vec3 from, Vec3 to, @Nullable Entity viewer) {
        if (level == null || viewer == null) {
            return false;
        }
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer)).getType() != HitResult.Type.MISS;
    }

    // 计算空间点到线段 [a, b] 的最短欧氏距离。
    public static double segmentDistance(Vec3 point, Vec3 a, Vec3 b) {
        Vec3 ab = b.subtract(a);
        double lenSq = ab.lengthSqr();
        if (lenSq < 1.0E-6D) {
            return point.distanceTo(a);
        }
        double t = Mth.clamp(point.subtract(a).dot(ab) / lenSq, 0.0D, 1.0D);
        return point.distanceTo(a.add(ab.scale(t)));
    }

    private static @Nullable Double solidTopY(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return null;
        }
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            return null;
        }
        return pos.getY() + shape.max(Direction.Axis.Y);
    }
}
