package org.hp.hpslib.entity;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.hp.hpslib.data.PlayerPersistentDataUtil;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

// 跨版本生物属性一次性初始化与修饰符管理工具（1.20.1 Forge）：
// 结合持久化 NBT 一次性标记，确保配置属性只在生物首次进入世界时应用一次，不覆盖整合包、指令或 KubeJS 的后续调整。
public final class HpsEntityAttributes {
    private HpsEntityAttributes() {
    }

    // 仅在实体首次应用时批量写入常见战斗基础属性（任意传入 <= 0 或 NaN 的项跳过修改），可选择按比例同步当前生命值。
    public static boolean applyBaseStatsOnce(
            @Nullable LivingEntity entity,
            @Nullable String appliedFlagKey,
            double maxHealth,
            double attackDamage,
            double armor,
            double armorToughness,
            double knockbackResistance,
            boolean keepHealthRatio
    ) {
        if (entity == null || entity.level().isClientSide || appliedFlagKey == null || appliedFlagKey.isEmpty()) {
            return false;
        }
        if (!PlayerPersistentDataUtil.markAppliedOnce(entity, appliedFlagKey)) {
            return false;
        }
        float ratio = keepHealthRatio ? HpsCombatUtil.healthRatio(entity) : 1.0F;
        if (ratio <= 0.0F) {
            ratio = 1.0F;
        }
        boolean healthChanged = false;
        if (Double.isFinite(maxHealth) && maxHealth > 0.0D) {
            healthChanged = setBaseValue(entity, Attributes.MAX_HEALTH, maxHealth);
        }
        if (Double.isFinite(attackDamage) && attackDamage > 0.0D) {
            setBaseValue(entity, Attributes.ATTACK_DAMAGE, attackDamage);
        }
        if (Double.isFinite(armor) && armor >= 0.0D) {
            setBaseValue(entity, Attributes.ARMOR, armor);
        }
        if (Double.isFinite(armorToughness) && armorToughness >= 0.0D) {
            setBaseValue(entity, Attributes.ARMOR_TOUGHNESS, armorToughness);
        }
        if (Double.isFinite(knockbackResistance) && knockbackResistance >= 0.0D) {
            setBaseValue(entity, Attributes.KNOCKBACK_RESISTANCE, knockbackResistance);
        }
        if (healthChanged) {
            float targetHp = Math.max(1.0F, entity.getMaxHealth() * Math.min(1.0F, ratio));
            entity.setHealth(targetHp);
        }
        return true;
    }

    // 安全设置实体指定属性的基础值，属性实例不存在或数值非法时返回 false。
    public static boolean setBaseValue(@Nullable LivingEntity entity, @Nullable Attribute attribute, double value) {
        if (entity == null || attribute == null || !Double.isFinite(value)) {
            return false;
        }
        AttributeInstance instance = entity.getAttribute(attribute);
        if (instance == null) {
            return false;
        }
        instance.setBaseValue(value);
        return true;
    }

    // 按稳定字符串标识写入永久属性修饰符（自动先移除旧值，跨版本统一支持字符串键避免 UUID/ResourceLocation 差异）。
    public static boolean setPermanentModifier(
            @Nullable LivingEntity entity,
            @Nullable Attribute attribute,
            String modifierKey,
            double amount,
            AttributeModifier.Operation operation
    ) {
        return setModifier(entity, attribute, modifierKey, amount, operation, true);
    }

    // 按稳定字符串标识写入临时属性修饰符（不落盘 NBT，适合转阶段或狂暴态临时加成）。
    public static boolean setTransientModifier(
            @Nullable LivingEntity entity,
            @Nullable Attribute attribute,
            String modifierKey,
            double amount,
            AttributeModifier.Operation operation
    ) {
        return setModifier(entity, attribute, modifierKey, amount, operation, false);
    }

    // 移除指定字符串标识对应的属性修饰符。
    public static boolean removeModifier(@Nullable LivingEntity entity, @Nullable Attribute attribute, String modifierKey) {
        if (entity == null || attribute == null || modifierKey == null || modifierKey.isEmpty()) {
            return false;
        }
        AttributeInstance instance = entity.getAttribute(attribute);
        if (instance == null) {
            return false;
        }
        UUID uuid = stableUuid(modifierKey);
        if (instance.getModifier(uuid) == null) {
            return false;
        }
        instance.removeModifier(uuid);
        return true;
    }

    // 仅在首次应用时写入一次永久倍率修饰符（如 +0.5 表示 1.5 倍），并在需要时按比例同步生命值。
    public static boolean applyMultipliedTotalOnce(
            @Nullable LivingEntity entity,
            String appliedFlagKey,
            @Nullable Attribute attribute,
            String modifierKey,
            double multiplierDelta,
            boolean syncHealthRatio
    ) {
        if (entity == null || entity.level().isClientSide || attribute == null || appliedFlagKey == null || appliedFlagKey.isEmpty()) {
            return false;
        }
        if (!PlayerPersistentDataUtil.markAppliedOnce(entity, appliedFlagKey)) {
            return false;
        }
        float ratio = HpsCombatUtil.healthRatio(entity);
        boolean ok = setPermanentModifier(entity, attribute, modifierKey, multiplierDelta, AttributeModifier.Operation.MULTIPLY_TOTAL);
        if (ok && syncHealthRatio && attribute == Attributes.MAX_HEALTH) {
            entity.setHealth(Math.max(1.0F, entity.getMaxHealth() * Math.min(1.0F, ratio <= 0.0F ? 1.0F : ratio)));
        }
        return ok;
    }

    // 由稳定字符串标识生成确定性 UUID，供 1.20.1 Modifier 去重使用。
    public static UUID stableUuid(String key) {
        return UUID.nameUUIDFromBytes(("hpslib:attr/" + key).getBytes(StandardCharsets.UTF_8));
    }

    private static boolean setModifier(
            @Nullable LivingEntity entity,
            @Nullable Attribute attribute,
            String modifierKey,
            double amount,
            AttributeModifier.Operation operation,
            boolean permanent
    ) {
        if (entity == null || attribute == null || modifierKey == null || modifierKey.isEmpty() || !Double.isFinite(amount)) {
            return false;
        }
        AttributeInstance instance = entity.getAttribute(attribute);
        if (instance == null) {
            return false;
        }
        UUID uuid = stableUuid(modifierKey);
        instance.removeModifier(uuid);
        if (Math.abs(amount) > 1.0E-9D) {
            AttributeModifier modifier = new AttributeModifier(uuid, modifierKey, amount, operation);
            if (permanent) {
                instance.addPermanentModifier(modifier);
            } else {
                instance.addTransientModifier(modifier);
            }
        }
        return true;
    }
}
