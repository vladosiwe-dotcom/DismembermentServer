package net.realisticdismemberment.core;

import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.network.HitEffectPayload;
import net.realisticdismemberment.network.ModNetwork;

/** Converts an injury into one compact effect packet; clients render blood and sounds from it. */
public final class EffectDispatcher {
    private EffectDispatcher() {}

    public static void send(LivingEntity target, CreatureAdapter adapter, HitInfo hit, InjuryOutcome outcome) {
        int flags = 0;
        BodyPart shown = hit.part();
        if (!outcome.severed.isEmpty()) {
            flags |= HitEffectPayload.FLAG_SEVERED;
            shown = outcome.severed.iterator().next();
        }
        if (!outcome.broken.isEmpty()) {
            flags |= HitEffectPayload.FLAG_BROKEN;
        }
        if (outcome.fatal) {
            flags |= HitEffectPayload.FLAG_FATAL;
        }
        if (hit.force() >= DismembermentConfig.STAGGER_FORCE.get()) {
            flags |= HitEffectPayload.FLAG_HEAVY;
        }
        if (outcome.decapitation) {
            flags |= HitEffectPayload.FLAG_DECAPITATION;
            shown = BodyPart.NECK;
        }
        if (outcome.projectile) {
            flags |= HitEffectPayload.FLAG_PROJECTILE;
        }
        if (outcome.penetrated) {
            flags |= HitEffectPayload.FLAG_PENETRATED;
        }
        float intensity = Math.min(4.0F, 0.4F + outcome.partDamageRatio * 2.0F + (hit.force() - 1.0F) * 0.4F);
        ModNetwork.sendEffect(target, new HitEffectPayload(target.getId(), shown.ordinal(), hit.point(), hit.direction(),
                hit.type().ordinal(), adapter.bloodType(target).ordinal(), Math.max(0.2F, intensity), flags));
    }
}
