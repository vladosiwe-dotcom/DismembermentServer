package net.realisticdismemberment.behavior;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.combat.CombatState;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.core.InjuryOutcome;
import net.realisticdismemberment.hit.HitInfo;

/**
 * Physical reactions to blows: force-scaled knockback, staggering, interrupted actions, loss of balance and
 * knock-downs. Integrations (Epic Fight) may replace the stagger with their own animations.
 */
public final class HitReactions {
    private record RecentHit(float force, long gameTime) {}

    private static final Map<LivingEntity, RecentHit> RECENT = new WeakHashMap<>();

    private HitReactions() {}

    public static void apply(LivingEntity target, HitInfo hit, InjuryOutcome outcome, boolean integrationReacted) {
        if (!DismembermentConfig.HIT_REACTIONS.get()) {
            return;
        }
        RECENT.put(target, new RecentHit(hit.force(), target.level().getGameTime()));
        if (integrationReacted || outcome.fatal) {
            return;
        }
        float staggerForce = DismembermentConfig.STAGGER_FORCE.get().floatValue();
        boolean heavy = hit.force() >= staggerForce || outcome.partDamageRatio >= 0.6F;
        boolean critical = outcome.changedFunction();

        boolean legHit = hit.part().kind() == BodyPart.Kind.LEG;
        boolean lostLeg = outcome.severed.stream().anyMatch(p -> p.kind() == BodyPart.Kind.LEG)
                || outcome.broken.stream().anyMatch(p -> p.kind() == BodyPart.Kind.LEG);
        // loss of balance: a crushing blow to the legs or the loss of one sends the target to the ground briefly
        boolean knockDown = (legHit && hit.force() >= staggerForce * 1.5F) || lostLeg || hit.force() >= staggerForce * 2.2F;
        if (knockDown && !CombatStates.has(target, CombatState.CRAWLING)) {
            CombatStates.knockDown(target, lostLeg ? 40 : 25);
        } else if (heavy || critical) {
            // interrupts the current action (bow, shield, eating, attack wind-up) and freezes the target briefly
            CombatStates.stagger(target, critical ? 24 : 12);
        } else {
            partReaction(target, hit, outcome);
        }
        if (hit.part() == BodyPart.TORSO && hit.type() != net.realisticdismemberment.hit.AttackType.OTHER && hit.shape() == net.realisticdismemberment.hit.HitShape.POINT) {
            // a blow to the trunk shoves the body along the blow
            Vec3 push = hit.direction().multiply(1.0, 0.0, 1.0);
            if (push.lengthSqr() > 1.0E-4) {
                push = push.normalize().scale(0.08 * Math.min(2.0F, hit.force()));
                target.push(push.x, 0.0, push.z);
                target.hurtMarked = true;
            }
        }
        // a severed limb flinches the body away from the blow
        if (!outcome.severed.isEmpty()) {
            Vec3 push = hit.direction().multiply(1.0, 0.0, 1.0).normalize().scale(0.25);
            target.push(push.x, 0.1, push.z);
            target.hurtMarked = true;
        }
    }

    /**
     * Lighter, part-specific reactions to an ordinary blow: a hit on a leg makes the creature stumble, a hit on the head
     * dazes it, a cut arm flinches (its next attack is delayed). All are short staggers, so the AI keeps running.
     */
    private static void partReaction(LivingEntity target, HitInfo hit, InjuryOutcome outcome) {
        if (outcome.partDamageRatio < 0.12F) {
            return;
        }
        switch (hit.part().kind()) {
            case LEG -> CombatStates.stagger(target, 6);
            case HEAD, NECK -> CombatStates.stagger(target, 10);
            case ARM -> CombatStates.stagger(target, 4);
            default -> { }
        }
    }

    /** Heavier blows throw the target further. */
    @SubscribeEvent
    public static void onKnockBack(LivingKnockBackEvent event) {
        RecentHit recent = RECENT.get(event.getEntity());
        if (recent == null || recent.gameTime() != event.getEntity().level().getGameTime()) {
            return;
        }
        float scale = 1.0F + Math.max(0.0F, recent.force() - 1.0F) * DismembermentConfig.KNOCKBACK_SCALE.get().floatValue();
        event.setStrength(event.getStrength() * Math.min(scale, 3.0F));
    }
}
