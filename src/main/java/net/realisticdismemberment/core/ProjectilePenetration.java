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

    /** Called from the damage pipeline (inside the projectile's hit) after a part was severed by it. */
    static void afterSever(Entity projectile, LivingEntity target, PartStats severedPart, InjuryOutcome outcome) {
        if (!DismembermentConfig.PENETRATION_ENABLED.get() || projectile.isRemoved()) {
            return;
        }
        Vec3 velocity = projectile.getDeltaMovement();
        double speed = velocity.length();
        double loss = severedPart.penetrationResistance() * DismembermentConfig.PENETRATION_ENERGY_LOSS.get() / mass(projectile);
        double residual = speed - loss;
        if (residual < DismembermentConfig.PENETRATION_MIN_SPEED.get() || speed < 1.0E-4) {
            return; // not enough energy: vanilla stops it (stuck, dropped or bounced as usual)
        }
        Vec3 newVelocity = velocity.scale(residual / speed);
        if (projectile instanceof ThrownTrident trident) {
            ignore(trident, target);
            TRIDENTS.add(new TridentRestore(trident, newVelocity));
            outcome.penetrated = true;
        } else if (projectile instanceof AbstractArrow arrow) {
            byte original = arrow.getPierceLevel();
            arrow.setPierceLevel((byte) (original + 1));
            ignore(arrow, target);
            arrow.setDeltaMovement(newVelocity);
            arrow.hasImpulse = true;
            ARROWS.add(new ArrowRestore(arrow, original));
            outcome.penetrated = true;
        }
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
