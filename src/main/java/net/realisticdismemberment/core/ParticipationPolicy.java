package net.realisticdismemberment.core;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.realisticdismemberment.config.DismembermentConfig;

/**
 * Central server-side rule of who takes part in the body-part system. Every path that creates or changes body
 * state (damage pipeline, Epic Fight, projectiles, API, commands, combat states, login sync) asks here first.
 * <p>
 * Players are excluded unless {@code players.allowPlayerDismemberment} is deliberately enabled; the per-player options
 * have no effect without that master switch.
 */
public final class ParticipationPolicy {
    private ParticipationPolicy() {}

    /** May this creature have body-part state at all? */
    public static boolean participates(LivingEntity entity) {
        if (entity instanceof Player) {
            return DismembermentConfig.SPEC.isLoaded() && DismembermentConfig.ALLOW_PLAYER_DISMEMBERMENT.get()
                    && DismembermentConfig.PLAYER_LIMB_DAMAGE.get();
        }
        return true;
    }

    /** May this creature lose parts? */
    public static boolean maySever(LivingEntity entity) {
        if (entity instanceof Player) {
            return participates(entity) && DismembermentConfig.PLAYER_SEVERING.get();
        }
        return true;
    }
}
