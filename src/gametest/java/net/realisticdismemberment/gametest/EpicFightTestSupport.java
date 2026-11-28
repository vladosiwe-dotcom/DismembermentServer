package net.realisticdismemberment.gametest;

import net.minecraft.world.entity.LivingEntity;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.damagesource.StunType;

/** Epic Fight calls used by the tests; only loaded when Epic Fight is present. */
final class EpicFightTestSupport {
    private EpicFightTestSupport() {}

    static boolean hasPatch(LivingEntity entity) {
        return EpicFightCapabilities.getEntityPatch(entity, LivingEntityPatch.class) != null;
    }

    static void knockDown(LivingEntity entity) {
        EpicFightCapabilities.getEntityPatch(entity, LivingEntityPatch.class).applyStun(StunType.KNOCKDOWN, 1.0F);
    }

    static boolean isPlayingStun(LivingEntity entity) {
        LivingEntityPatch<?> patch = EpicFightCapabilities.getEntityPatch(entity, LivingEntityPatch.class);
        return patch.isStunned() || patch.getEntityState().hurt();
    }

    /** Puts any player (mock players included) in Epic Fight or vanilla mode; false when it has no player patch. */
    static boolean setMode(net.minecraft.world.entity.player.Player player, boolean epicFight) {
        yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch<?> patch =
                EpicFightCapabilities.getEntityPatch(player, yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch.class);
        if (patch == null) {
            return false;
        }
        patch.toMode(epicFight ? yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch.PlayerMode.EPICFIGHT
                : yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch.PlayerMode.VANILLA, false);
        return true;
    }

    /** Switches a server player to Epic Fight's vanilla (non-battle) mode, synchronised to the client. */
    static void vanillaMode(net.minecraft.server.level.ServerPlayer player) {
        yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch patch =
                EpicFightCapabilities.getEntityPatch(player, yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch.class);
        if (patch != null) {
            patch.toVanillaMode(true);
        }
    }

    /** Switches a server player to Epic Fight's battle mode (synchronised to the client by Epic Fight). */
    static void battleMode(net.minecraft.server.level.ServerPlayer player) {
        yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch patch =
                EpicFightCapabilities.getEntityPatch(player, yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch.class);
        if (patch != null) {
            patch.toEpicFightMode(true);
        }
    }
}
