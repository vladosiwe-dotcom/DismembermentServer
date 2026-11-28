package net.realisticdismemberment.core;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.anatomy.PartStats;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.PartCondition;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.hit.AttackType;
import net.realisticdismemberment.hit.HitInfo;
import org.jetbrains.annotations.Nullable;

/**
 * The single place where the chance that a blow cuts a critically damaged part off is computed.
 * <pre>
 * chance = min(0.9, severChance
 *               x weapon      (slash: 0.8 x cutting efficiency; pierce: 0.1 x (1 + 2 x efficiency); blunt: 0.03)
 *               x force       (0.75 + 0.25 x force, 0.75 .. 1.5)
 *               x condition   (1.2 when the part was already critically damaged before this blow)
 *               x accumulation(1 + accumulationBonus x min(1, accumulated / (1.5 x part health)))
 *               x low health  (neck only: 1 + lowHealthBonus x (1 - health / max health))
 *               x launcher    (bow or crossbow multiplier for arrows)
 *               / sever resistance of the part)
 * </pre>
 * Every factor is bounded, so stacking them cannot reach certainty. A blow below the sever threshold (share of the
 * part's health dealt in one blow) never cuts.
 */
public final class SeverFormula {
    private SeverFormula() {}

    public static boolean roll(LivingEntity target, BodyPart part, HitInfo hit, AttackType type, float cutting, PartStats stats,
                               float blowRatio, PartCondition before, float accumulatedRatio, @Nullable Entity projectile) {
        double threshold = DismembermentConfig.SEVER_THRESHOLD.get();
        if (blowRatio < threshold) {
            debug(target, part, "no: blow %.2f of the part's health is below the threshold %.2f", blowRatio, threshold);
            return false;
        }
        double chance = chance(target, part, hit, type, cutting, stats, before, accumulatedRatio, projectile, true);
        float roll = target.getRandom().nextFloat();
        debug(target, part, "%s: roll %.3f vs chance %.3f", roll < chance ? "CUT" : "no", roll, chance);
        return roll < chance;
    }

    public static double chance(LivingEntity target, BodyPart part, HitInfo hit, AttackType type, float cutting, PartStats stats,
                                PartCondition before, float accumulatedRatio, @Nullable Entity projectile, boolean log) {
        float weapon = switch (type) {
            case SLASH -> 0.8F * Mth.clamp(cutting, 0.0F, 2.0F);
            case PIERCE -> 0.1F * (1.0F + 2.0F * cutting);
            case BLUNT -> 0.03F;
            default -> type.severFactor() * 0.8F;
        };
        float force = Mth.clamp(0.75F + 0.25F * hit.force(), 0.75F, 1.5F);
        float condition = before == PartCondition.BROKEN ? 1.2F : 1.0F;
        float accumulation = 1.0F + DismembermentConfig.ACCUMULATION_SEVER_BONUS.get().floatValue()
                * Mth.clamp(accumulatedRatio / 1.5F, 0.0F, 1.0F);
        float lowHealth = 1.0F;
        if (part == BodyPart.NECK && target.getMaxHealth() > 0.0F) {
            float healthRatio = Mth.clamp(target.getHealth() / target.getMaxHealth(), 0.0F, 1.0F);
            lowHealth = 1.0F + DismembermentConfig.LOW_HEALTH_DECAPITATION_BONUS.get().floatValue() * (1.0F - healthRatio);
        }
        float launcher = 1.0F;
        if (projectile instanceof AbstractArrow arrow && !(projectile instanceof net.minecraft.world.entity.projectile.ThrownTrident)) {
            launcher = (arrow.shotFromCrossbow() ? DismembermentConfig.CROSSBOW_SEVER_MULTIPLIER.get() : DismembermentConfig.BOW_SEVER_MULTIPLIER.get()).floatValue();
        }
        double raw = DismembermentConfig.SEVER_CHANCE.get() * weapon * force * condition * accumulation * lowHealth * launcher / stats.severResistance();
        double chance = Math.min(DamageProcessor.MAX_SEVER_CHANCE, raw);
        if (log) {
            debug(target, part, "type=%s cutting=%.2f weapon=%.3f force=%.2f(%.2f) condition=%.2f accumulation=%.2f lowHealth=%.2f launcher=%.2f resistance=%.2f -> %.3f (capped %.3f)",
                    type, cutting, weapon, force, hit.force(), condition, accumulation, lowHealth, launcher, stats.severResistance(), raw, chance);
        }
        return chance;
    }

    private static void debug(LivingEntity target, BodyPart part, String format, Object... args) {
        if (DismembermentConfig.DEBUG_LOGGING.get()) {
            RealisticDismemberment.LOGGER.info("[sever] {} #{} {}: {}", target.getType().toShortString(), target.getId(), part.id(), String.format(format, args));
        }
    }
}
