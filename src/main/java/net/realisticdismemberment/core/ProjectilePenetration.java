package net.realisticdismemberment.core;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.realisticdismemberment.anatomy.PartStats;
import net.realisticdismemberment.config.DismembermentConfig;

/**
 * Lets the projectile that cut a limb off keep flying: the very same entity, slowed by the energy it spent passing
 * through the part. It ignores the creature it just went through (no repeated hit next tick) and may strike the next
 * one, after which normal vanilla rules apply again.
 * <p>
 * Arrows: vanilla discards an arrow after a successful hit unless it has a pierce level, so the pierce level is
 * raised by one for the rest of this tick. Tridents: vanilla stops a trident after any hit, so its flight is
 * restored at the end of the tick.
 */
public final class ProjectilePenetration {
    private record ArrowRestore(AbstractArrow arrow, byte pierceLevel) {}

    private record TridentRestore(ThrownTrident trident, Vec3 velocity) {}

    private static final List<ArrowRestore> ARROWS = new ArrayList<>();
    private static final List<TridentRestore> TRIDENTS = new ArrayList<>();

    private ProjectilePenetration() {}

    /** Mass factor: heavier projectiles keep more of their speed through flesh. */
    private static float mass(Entity projectile) {
        if (projectile instanceof ThrownTrident) {
            return 2.0F;
        }
        if (projectile instanceof AbstractArrow arrow && arrow.shotFromCrossbow()) {
            return 1.25F;
        }
        return 1.0F;
    }

    /** How many creatures each projectile has passed through. */
    private static final java.util.Map<Entity, Integer> PASSES = new java.util.WeakHashMap<>();

    /**
     * Called from the damage pipeline (inside the projectile's hit). Decides between passing through (cut limb or,
     * with enough energy, intact limb or body; never the skull) and stopping in the creature, where an arrow stays
     * stuck in the part it hit.
     */
    static void afterHit(Entity projectile, LivingEntity target, net.realisticdismemberment.bodypart.BodyPart part, PartStats stats,
                         boolean severed, InjuryOutcome outcome) {
        if (projectile.isRemoved()) {
            return;
        }
        if (tryPass(projectile, target, part, stats, severed, outcome)) {
            return;
        }
        // stopped: arrows and bolts stay stuck where they hit (vanilla counts them; tridents fall off)
        if (projectile instanceof AbstractArrow && !(projectile instanceof ThrownTrident) && !severed) {
            var state = BodyStates.get(target);
            if (!state.isMissing(part)) {
                state.addStuck(part);
            }
        }
    }

    private static boolean tryPass(Entity projectile, LivingEntity target, net.realisticdismemberment.bodypart.BodyPart part, PartStats stats,
                                   boolean severed, InjuryOutcome outcome) {
        if (!DismembermentConfig.PENETRATION_ENABLED.get()) {
            return false;
        }
        int passes = PASSES.getOrDefault(projectile, 0);
        if (passes >= DismembermentConfig.MAX_PENETRATIONS.get()) {
            return false;
        }
        if (!severed && (!DismembermentConfig.PENETRATE_UNSEVERED.get() || part == net.realisticdismemberment.bodypart.BodyPart.HEAD)) {
            return false; // the skull stops projectiles
        }
        Vec3 velocity = projectile.getDeltaMovement();
        double speed = velocity.length();
        double loss = stats.penetrationResistance() * DismembermentConfig.PENETRATION_ENERGY_LOSS.get() / mass(projectile);
        if (!severed) {
            loss *= 1.5; // going through an intact part costs more than through the cut
        }
        double residual = speed - loss;
        if (residual < DismembermentConfig.PENETRATION_MIN_SPEED.get() || speed < 1.0E-4) {
            return false; // not enough energy: vanilla stops it (stuck, dropped or bounced as usual)
        }
        Vec3 newVelocity = velocity.scale(residual / speed);
        if (projectile instanceof ThrownTrident trident) {
            ignore(trident, target);
            TRIDENTS.add(new TridentRestore(trident, newVelocity));
        } else if (projectile instanceof AbstractArrow arrow) {
            byte original = arrow.getPierceLevel();
            arrow.setPierceLevel((byte) (original + 1));
            ignore(arrow, target);
            arrow.setDeltaMovement(newVelocity);
            arrow.hasImpulse = true;
            ARROWS.add(new ArrowRestore(arrow, original));
        } else {
            return false;
        }
        PASSES.put(projectile, passes + 1);
        outcome.penetrated = true;
        return true;
    }

    private static void ignore(AbstractArrow projectile, LivingEntity target) {
        if (projectile.piercingIgnoreEntityIds == null) {
            projectile.piercingIgnoreEntityIds = new IntOpenHashSet(5);
        }
        projectile.piercingIgnoreEntityIds.add(target.getId());
    }

    /** End of tick: arrows get their own pierce level back, tridents fly on. */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!ARROWS.isEmpty()) {
            for (ArrowRestore restore : ARROWS) {
                if (!restore.arrow().isRemoved()) {
                    restore.arrow().setPierceLevel(restore.pierceLevel());
                }
            }
            ARROWS.clear();
        }
        if (!TRIDENTS.isEmpty()) {
            for (TridentRestore restore : TRIDENTS) {
                ThrownTrident trident = restore.trident();
                if (!trident.isRemoved()) {
                    trident.dealtDamage = false;
                    trident.setDeltaMovement(restore.velocity());
                    trident.hasImpulse = true;
                    if (Boolean.getBoolean("realisticdismemberment.debugHits")) {
                        net.realisticdismemberment.RealisticDismemberment.LOGGER.info("Trident restored v={} pos={} inGround={} noPhysics={}",
                                restore.velocity(), trident.position(), trident.isNoPhysics(), trident.isNoPhysics());
                    }
                }
            }
            TRIDENTS.clear();
        }
    }
}
