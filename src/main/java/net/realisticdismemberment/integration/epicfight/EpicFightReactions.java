package net.realisticdismemberment.integration.epicfight;

import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.combat.CombatState;
import net.realisticdismemberment.combat.CombatStates;
import yesman.epicfight.api.event.types.entity.ApplyStunEvent;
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

    /** Injuries are turned into combat states by the core; the animation is played in {@link #onCombatState}. */
    @Override
    public boolean onInjury(LivingEntity target, HitInfo hit, InjuryOutcome outcome) {
        return false;
    }

    /** Our stagger and knock-down play as Epic Fight's own hit animations (synchronised by Epic Fight). */
    @Override
    public void onCombatState(LivingEntity entity, CombatState state, int ticks) {
        if (!DismembermentConfig.EPICFIGHT_STUN_REACTIONS.get() || (state != CombatState.STAGGER && state != CombatState.KNOCKDOWN)) {
            return;
        }
        LivingEntityPatch<?> patch = EpicFightCapabilities.getEntityPatch(entity, LivingEntityPatch.class);
        if (patch == null || patch.isLogicalClient()) {
            return;
        }
        MIRRORING.set(true);
        try {
            patch.applyStun(state == CombatState.KNOCKDOWN ? StunType.KNOCKDOWN : StunType.LONG, ticks / 20.0F);
        } finally {
            MIRRORING.set(false);
        }
    }

    private static final ThreadLocal<Boolean> MIRRORING = ThreadLocal.withInitial(() -> false);

    /**
     * The other direction: when Epic Fight stuns a creature by itself (its own heavy attacks), the matching combat
     * state is recorded so that, for example, hits on a knocked-down body use the lying hit zones.
     */
    public static void onEpicFightStun(ApplyStunEvent event) {
        if (MIRRORING.get() || !(event.getEntityPatch().getOriginal() instanceof LivingEntity entity) || entity.level().isClientSide) {
            return;
        }
        StunType type = event.getStunType();
        int ticks = Math.max(10, Math.round(event.getStunTime() * 20.0F));
        if (type == StunType.KNOCKDOWN) {
            CombatStates.mirrorIntegrationState(entity, CombatState.KNOCKDOWN, Math.max(ticks, 30));
        } else if (type == StunType.LONG || type == StunType.HOLD) {
            CombatStates.mirrorIntegrationState(entity, CombatState.STAGGER, ticks);
        }
    }
}
