package net.realisticdismemberment.behavior;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.realisticdismemberment.bodypart.BodyPart;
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
        if (integrationReacted) {
            return;
        }
        float staggerForce = DismembermentConfig.STAGGER_FORCE.get().floatValue();
        boolean heavy = hit.force() >= staggerForce || outcome.partDamageRatio >= 0.6F;
        boolean critical = outcome.changedFunction();

        if (heavy || critical) {
            // interrupt whatever the target was doing: drawing a bow, blocking, eating, winding up an attack
            target.stopUsingItem();
            if (target instanceof Player player) {
                player.resetAttackStrengthTicker();
            }
            if (target instanceof Mob mob) {
                mob.getNavigation().stop();
            }
            int duration = critical ? 30 : 14;
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, duration, critical ? 3 : 1, false, false, false));
        }

        boolean legHit = hit.part().kind() == BodyPart.Kind.LEG;
        boolean lostLeg = outcome.severed.stream().anyMatch(p -> p.kind() == BodyPart.Kind.LEG)
                || outcome.broken.stream().anyMatch(p -> p.kind() == BodyPart.Kind.LEG);
        // loss of balance: a crushing blow to the legs or the loss of one sends the target to the ground briefly
        if ((legHit && hit.force() >= staggerForce * 1.5F) || lostLeg || hit.force() >= staggerForce * 2.2F) {
            if (!BehaviorController.isProne(target)) {
                BehaviorController.knockDown(target, lostLeg ? 40 : 25);
            }
        }
        // a severed limb flinches the body away from the blow
        if (!outcome.severed.isEmpty()) {
            Vec3 push = hit.direction().multiply(1.0, 0.0, 1.0).normalize().scale(0.25);
            target.push(push.x, 0.1, push.z);
            target.hurtMarked = true;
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
