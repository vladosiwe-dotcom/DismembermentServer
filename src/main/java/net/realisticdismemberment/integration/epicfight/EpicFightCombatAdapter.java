package net.realisticdismemberment.integration.epicfight;

import net.minecraft.world.entity.player.Player;
import net.realisticdismemberment.combat.integration.CombatAdapter;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

/**
 * Epic Fight owns a player's attacks while the player is in Epic Fight (battle) mode: its attack animations, phases
 * and weapon colliders deliver the blows, and {@link EpicFightHitProvider} locates them. In vanilla mode the mod's
 * directional attacks are used instead. The mode is read from the player's patch on either side.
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
        PlayerPatch<?> patch = EpicFightCapabilities.getEntityPatch(player, PlayerPatch.class);
        return patch != null && patch.isEpicFightMode();
    }
}
