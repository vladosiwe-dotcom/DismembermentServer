package net.realisticdismemberment.combat.integration;

import net.minecraft.world.entity.player.Player;

/**
 * A combat system that owns a player's melee attacks. Exactly one adapter owns a player at any moment, so an attack
 * is never processed twice: when Epic Fight's battle mode owns the player, its own animations and colliders deliver
 * the attacks (located by its hit provider); otherwise the mod's directional attacks do.
 */
public interface CombatAdapter {
    String name();

    /** True when this adapter owns the player's attacks right now (checked on both sides). */
    boolean owns(Player player);

    /** True for the mod's own directional attacks. */
    default boolean directional() {
        return false;
    }
}
