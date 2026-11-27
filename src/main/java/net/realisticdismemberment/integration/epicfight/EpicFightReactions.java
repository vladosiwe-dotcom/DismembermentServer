package net.realisticdismemberment.integration.epicfight;

import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.core.InjuryOutcome;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.integration.CombatIntegration;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.damagesource.StunType;

/**
 * Limb loss interrupts Epic Fight creatures with Epic Fight's own hit animations: losing a leg knocks the creature
 * down, losing an arm or breaking a bone staggers it. The stun is played (and synchronised) by Epic Fight itself.
 */
public final class EpicFightReactions implements CombatIntegration {
    @Override
    public String name() {
        return "epicfight";
    }

    @Override
    public boolean onInjury(LivingEntity target, HitInfo hit, InjuryOutcome outcome) {
        if (!DismembermentConfig.EPICFIGHT_STUN_REACTIONS.get() || !outcome.changedFunction() || outcome.fatal) {
            return false;
        }
        LivingEntityPatch<?> patch = EpicFightCapabilities.getEntityPatch(target, LivingEntityPatch.class);
        if (patch == null || patch.isLogicalClient()) {
            return false;
        }
        boolean legLost = outcome.severed.stream().anyMatch(p -> p.kind() == BodyPart.Kind.LEG)
                || outcome.broken.stream().anyMatch(p -> p.kind() == BodyPart.Kind.LEG);
        StunType stun = legLost ? StunType.KNOCKDOWN : StunType.LONG;
        return patch.applyStun(stun, 0.8F);
    }
}
