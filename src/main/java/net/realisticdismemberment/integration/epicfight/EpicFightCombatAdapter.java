package net.realisticdismemberment.integration.epicfight;

import net.minecraft.world.entity.player.Player;
import net.realisticdismemberment.combat.integration.CombatAdapter;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

/**
 * With Epic Fight installed, Epic Fight owns every player's melee attacks: in battle mode its attack animations, phases
 * and weapon colliders deliver the blows (located by {@link EpicFightHitProvider}); in its vanilla mode the attacks are
 * plain vanilla attacks. The mod's own directional combat is never used next to Epic Fight, so one blow is never
 * handled by two combat systems.
 */
public final class EpicFightCombatAdapter implements CombatAdapter {
    public static final EpicFightCombatAdapter INSTANCE = new EpicFightCombatAdapter();

    private EpicFightCombatAdapter() {}

    @Override
    public String name() {
        return "epicfight";
    }

    @Override
    public boolean owns(Player player) {
        return true;
    }

    /** Whether the player is in Epic Fight's battle mode (its attack animations); false for vanilla mode. */
    public static boolean battleMode(Player player) {
        PlayerPatch<?> patch = EpicFightCapabilities.getEntityPatch(player, PlayerPatch.class);
        return patch != null && patch.isEpicFightMode();
    }
}
