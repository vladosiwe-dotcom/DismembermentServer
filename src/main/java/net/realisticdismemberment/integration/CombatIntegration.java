package net.realisticdismemberment.integration;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.core.InjuryOutcome;
import net.realisticdismemberment.hit.HitInfo;

/**
 * Optional hooks for combat mods beyond hit location (which is a {@link net.realisticdismemberment.hit.HitContextProvider}).
 * Lets an integration replace generic hit reactions with its own (e.g. another mod's stun animations).
 */
public interface CombatIntegration {
    List<CombatIntegration> REGISTERED = new CopyOnWriteArrayList<>();

    String name();

    /**
     * Called on the server after an injury was applied.
     * @return true when the integration played its own reaction and the generic stagger should be skipped
     */
    boolean onInjury(LivingEntity target, HitInfo hit, InjuryOutcome outcome);

    /**
     * A timed combat state ({@link net.realisticdismemberment.combat.CombatState#STAGGER},
     * {@link net.realisticdismemberment.combat.CombatState#KNOCKDOWN}) just started on the server; play the
     * integration's own animation for it. Default: nothing.
     */
    default void onCombatState(LivingEntity entity, net.realisticdismemberment.combat.CombatState state, int ticks) {
    }

    static void register(CombatIntegration integration) {
        REGISTERED.removeIf(i -> i.name().equals(integration.name()));
        REGISTERED.add(integration);
    }

    static boolean dispatch(LivingEntity target, HitInfo hit, InjuryOutcome outcome) {
        boolean handled = false;
        for (CombatIntegration integration : REGISTERED) {
            handled |= integration.onInjury(target, hit, outcome);
        }
        return handled;
    }
}
