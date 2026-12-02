package net.realisticdismemberment.combat.integration;

import net.minecraft.world.entity.player.Player;

/**
 * A combat system that owns a player's melee attacks. Exactly one adapter owns a player at any moment, so an attack
 * is never processed twice. The mod's own directional attacks are the default owner; another combat mod could register
 * an adapter that takes players over.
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
