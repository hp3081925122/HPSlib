package org.hp.hpslib.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

// 通用 3D 飞行生物避障与防卡死转向器：
// 基于实体碰撞箱扫掠探测前方阻挡与卡顿状态，自动选择通畅且贴近原目标方向的临时绕行点，适合巨龙、云鲸、飞碟等空战生物。
public final class HpsFlightAvoidance {
    private final Mob mob;
    private @Nullable Vec3 escapeTarget;
    private @Nullable Vec3 progressPosition;
    private int escapeUntilTick;
    private int nextCheckTick;
    private int progressTick;
    private int lastSteerTick = -1;

    public HpsFlightAvoidance(Mob mob) {
        this.mob = Objects.requireNonNull(mob, "mob");
    }

    // 重置避障与卡死检测状态（在切换目标或结束飞行动作时调用）。
    public void reset() {
        this.escapeTarget = null;
        this.progressPosition = null;
        this.escapeUntilTick = 0;
        this.nextCheckTick = 0;
        this.progressTick = 0;
        this.lastSteerTick = -1;
    }

    // 根据期望飞向的目标坐标返回经避障修正后的实际引导坐标。
    public Vec3 steer(Vec3 target) {
        Objects.requireNonNull(target, "target");
        int tick = this.mob.tickCount;
        if (this.lastSteerTick < tick - 1) {
            reset();
        }
        this.lastSteerTick = tick;

        Vec3 delta = target.subtract(this.mob.position());
        if (delta.lengthSqr() < 0.25D) {
            this.escapeTarget = null;
            this.progressPosition = null;
            return target;
        }
        if (tick < this.nextCheckTick) {
            return this.escapeTarget == null ? target : this.escapeTarget;
        }
        this.nextCheckTick = tick + 4;

        boolean stuck = false;
        if (this.progressPosition == null) {
            this.progressPosition = this.mob.position();
            this.progressTick = tick;
        } else if (tick - this.progressTick >= 20) {
            stuck = this.progressPosition.distanceToSqr(this.mob.position()) < 0.04D;
            this.progressPosition = this.mob.position();
            this.progressTick = tick;
        }

        if (!stuck && this.escapeTarget != null && tick < this.escapeUntilTick
                && this.escapeTarget.distanceToSqr(this.mob.position()) > 0.36D
                && isPathClear(this.escapeTarget.subtract(this.mob.position()))) {
            return this.escapeTarget;
        }
        this.escapeTarget = null;

        double probeLen = Math.min(6.0D, Math.max(2.0D, this.mob.getBbWidth() * 0.5D + this.mob.getDeltaMovement().length() * 6.0D));
        Vec3 direction = delta.normalize();
        if (!stuck && isPathClear(direction.scale(Math.min(probeLen, delta.length())))) {
            return target;
        }

        Vec3 forward = new Vec3(direction.x, 0.0D, direction.z);
        forward = forward.lengthSqr() < 0.01D ? new Vec3(1.0D, 0.0D, 0.0D) : forward.normalize();
        Vec3 side = new Vec3(-forward.z, 0.0D, forward.x);

        Vec3[] candidates = {
                forward.add(0.0D, 0.8D, 0.0D),
                forward.add(side),
                forward.subtract(side),
                new Vec3(0.0D, 1.0D, 0.0D),
                side.add(0.0D, 0.5D, 0.0D),
                side.scale(-1.0D).add(0.0D, 0.5D, 0.0D),
                side,
                side.scale(-1.0D),
                new Vec3(0.0D, -1.0D, 0.0D),
                forward.scale(-1.0D)
        };

        Vec3 selected = Vec3.ZERO;
        double bestScore = -Double.MAX_VALUE;
        for (int pass = 0; pass < 2; pass++) {
            double dist = pass == 0 ? probeLen : probeLen * 0.5D;
            for (Vec3 candidate : candidates) {
                Vec3 heading = candidate.normalize();
                Vec3 offset = heading.scale(dist);
                if (!isPathClear(offset)) {
                    continue;
                }
                double score = heading.dot(direction) + heading.y * 0.15D;
                if (score > bestScore) {
                    bestScore = score;
                    selected = offset;
                }
            }
            if (selected.lengthSqr() > 0.0D) {
                break;
            }
        }

        this.escapeTarget = this.mob.position().add(selected);
        this.escapeUntilTick = tick + 20;
        this.mob.setDeltaMovement(this.mob.getDeltaMovement().scale(0.5D));
        return this.escapeTarget;
    }

    // 检查实体碰撞箱沿 offset 扫掠路径是否已加载且无方块阻挡。
    @SuppressWarnings("deprecation")
    public boolean isPathClear(Vec3 offset) {
        AABB swept = this.mob.getBoundingBox().deflate(0.05D).expandTowards(offset);
        return this.mob.level().hasChunksAt(
                BlockPos.containing(swept.minX, swept.minY, swept.minZ),
                BlockPos.containing(swept.maxX, swept.maxY, swept.maxZ)
        ) && !this.mob.level().getBlockCollisions(this.mob, swept).iterator().hasNext();
    }
}
